package com.filemate.server.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.filemate.server.domain.dto.BaselineFilesDTO;
import com.filemate.server.domain.dto.SyncChangesDTO;
import com.filemate.server.domain.po.FmClientDevice;
import com.filemate.server.domain.po.FmCloudFileActivity;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.domain.po.FmCloudVirtualCategory;
import com.filemate.server.domain.po.FmCloudVirtualCategoryFile;
import com.filemate.server.domain.po.FmSyncChangeLog;
import com.filemate.server.domain.vo.SyncChangesVO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.FmClientDeviceMapper;
import com.filemate.server.mapper.FmCloudFileActivityMapper;
import com.filemate.server.mapper.FmCloudFileIndexMapper;
import com.filemate.server.mapper.FmCloudVirtualCategoryFileMapper;
import com.filemate.server.mapper.FmCloudVirtualCategoryMapper;
import com.filemate.server.mapper.FmSyncChangeLogMapper;
import com.filemate.server.service.ICloudIncrementalSyncService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 严格按 clientSequence 应用 Android Outbox 变更。
 *
 * <p>幂等日志、业务表和设备检查点处于同一个数据库事务中。即使某个业务变更被拒绝，
 * 该序号也会被记录并向前推进，避免后续变更永久堵塞。</p>
 */
@Service
@RequiredArgsConstructor
public class CloudIncrementalSyncServiceImpl implements ICloudIncrementalSyncService {

    private static final Set<String> FILE_UPSERT_KEYS = Set.of(
            "fileUid", "localFileId", "displayName", "extension", "mimeType", "category",
            "sizeBytes", "modifiedAtMillis", "discoveredAtMillis", "sourceType",
            "parentDisplayName", "favorite", "processed", "present", "clientVersion"
    );
    private static final Set<String> FILE_DELETE_KEYS = Set.of("fileUid", "clientVersion");
    private static final Set<String> ACTIVITY_KEYS = Set.of(
            "activityUid", "actionType", "fileUid", "fileName", "sourceType",
            "detail", "occurredAtMillis", "clientVersion"
    );
    private static final Set<String> CATEGORY_KEYS = Set.of(
            "categoryUid", "name", "colorToken", "iconToken", "sortOrder", "clientVersion"
    );
    private static final Set<String> CATEGORY_DELETE_KEYS = Set.of("categoryUid", "clientVersion");
    private static final Set<String> CATEGORY_FILE_KEYS = Set.of(
            "categoryUid", "fileUid", "assigned", "clientVersion"
    );

    private final FmClientDeviceMapper deviceMapper;
    private final FmCloudFileIndexMapper fileMapper;
    private final FmCloudFileActivityMapper activityMapper;
    private final FmCloudVirtualCategoryMapper categoryMapper;
    private final FmCloudVirtualCategoryFileMapper categoryFileMapper;
    private final FmSyncChangeLogMapper changeLogMapper;

    @Override
    @Transactional
    public SyncChangesVO applyChanges(
            SyncChangesDTO request,
            Long principalId,
            String principalType
    ) {
        requireSupportedPrincipal(principalType);
        requireUuid(request.getDeviceId(), "deviceId");
        requireUuid(request.getGenerationId(), "generationId");

        LambdaQueryWrapper<FmClientDevice> deviceQuery = new LambdaQueryWrapper<FmClientDevice>()
                .eq(FmClientDevice::getPublicId, request.getDeviceId());
        if ("ACCOUNT".equals(principalType)) {
            deviceQuery.eq(FmClientDevice::getUserId, principalId)
                    .isNull(FmClientDevice::getGuestId);
        } else {
            deviceQuery.eq(FmClientDevice::getGuestId, principalId)
                    .isNull(FmClientDevice::getUserId);
        }
        deviceQuery.last("FOR UPDATE");
        FmClientDevice device = deviceMapper.selectOne(deviceQuery);
        if (device == null) {
            throw new BusinessException(ApiErrorCode.DEVICE_NOT_FOUND);
        }
        if (device.getRevokedAt() != null || Boolean.FALSE.equals(device.getSyncEnabled())) {
            throw new BusinessException(ApiErrorCode.DEVICE_REVOKED);
        }
        if (!Objects.equals(device.getCurrentGenerationId(), request.getGenerationId())) {
            throw new BusinessException(ApiErrorCode.SYNC_GENERATION_MISMATCH);
        }
        if (!"COMPLETED".equals(device.getBaselineStatus())) {
            throw new BusinessException(ApiErrorCode.SYNC_BASELINE_REQUIRED);
        }

        long lastSequence = valueOrZero(device.getLastClientSequence());
        long lastRevision = valueOrZero(device.getLastServerRevision());
        List<SyncChangesVO.ResultItem> results = new ArrayList<>();

        for (SyncChangesDTO.Change change : request.getChanges()) {
            requireUuid(change.getClientChangeId(), "clientChangeId");
            requireUuid(change.getEntityUid(), "entityUid");

            FmSyncChangeLog prior = findPrior(device.getId(), request.getGenerationId(), change);
            if (prior != null) {
                verifyDuplicate(prior, change);
                results.add(toResult(prior, null));
                lastRevision = Math.max(lastRevision, prior.getId());
                continue;
            }
            if (change.getClientSequence() != lastSequence + 1) {
                throw new BusinessException(
                        ApiErrorCode.SYNC_SEQUENCE_GAP,
                        "期望 clientSequence=" + (lastSequence + 1)
                                + "，实际为 " + change.getClientSequence()
                );
            }

            FmSyncChangeLog log = new FmSyncChangeLog();
            log.setDeviceId(device.getId());
            log.setGenerationId(request.getGenerationId());
            log.setClientChangeId(change.getClientChangeId());
            log.setClientSequence(change.getClientSequence());
            log.setEntityType(change.getEntityType());
            log.setEntityUid(change.getEntityUid());
            log.setOperationType(change.getOperationType());
            log.setPayloadHash(change.getPayloadHash());
            log.setResultStatus("APPLIED");
            changeLogMapper.insert(log);

            ApplyResult applied;
            try {
                applied = applyBusinessChange(device, request.getGenerationId(), change, log.getId());
            } catch (PayloadException ex) {
                applied = ApplyResult.rejected(ex.code, ex.getMessage());
            }
            log.setResultStatus(applied.status);
            log.setErrorCode(applied.errorCode);
            changeLogMapper.updateById(log);

            lastSequence = change.getClientSequence();
            lastRevision = log.getId();
            results.add(toResult(log, applied.message));
        }

        Instant now = Instant.now();
        device.setLastClientSequence(lastSequence);
        device.setLastServerRevision(lastRevision);
        device.setLastSyncAt(now);
        deviceMapper.updateById(device);
        return SyncChangesVO.builder()
                .deviceId(device.getPublicId())
                .generationId(device.getCurrentGenerationId())
                .lastClientSequence(lastSequence)
                .lastServerRevision(lastRevision)
                .results(results)
                .lastSyncAt(now)
                .build();
    }

    private ApplyResult applyBusinessChange(
            FmClientDevice device,
            String generationId,
            SyncChangesDTO.Change change,
            long revision
    ) {
        return switch (change.getEntityType()) {
            case "FILE" -> applyFile(device, generationId, change, revision);
            case "ACTIVITY" -> applyActivity(device, generationId, change, revision);
            case "CATEGORY" -> applyCategory(device, generationId, change, revision);
            case "CATEGORY_FILE" -> applyCategoryFile(device, change, revision);
            default -> ApplyResult.rejected("ENTITY_TYPE_UNSUPPORTED", "不支持的同步实体");
        };
    }

    private ApplyResult applyFile(
            FmClientDevice device,
            String generationId,
            SyncChangesDTO.Change change,
            long revision
    ) {
        Map<String, Object> payload = change.getPayload();
        boolean delete = "DELETE".equals(change.getOperationType());
        requireOnlyKeys(payload, delete ? FILE_DELETE_KEYS : FILE_UPSERT_KEYS);
        String fileUid = requiredString(payload, "fileUid", 36);
        requireSameUid(change.getEntityUid(), fileUid);
        long version = requiredLong(payload, "clientVersion", 1);
        requireSameVersion(change, version);

        FmCloudFileIndex stored = findFile(device.getId(), fileUid);
        if (delete) {
            if (stored == null || version < valueOrZero(stored.getClientVersion())) {
                return ApplyResult.ignored();
            }
            if (version == valueOrZero(stored.getClientVersion())) {
                return stored.getDeletedAt() != null || Boolean.FALSE.equals(stored.getIsPresent())
                        ? ApplyResult.ignored()
                        : ApplyResult.conflict("同一文件版本同时包含更新和删除");
            }
            Instant now = Instant.now();
            stored.setGenerationId(generationId);
            stored.setClientVersion(version);
            stored.setServerRevision(revision);
            stored.setIsPresent(false);
            stored.setDeletedAt(now);
            stored.setLastSyncedAt(now);
            fileMapper.updateById(stored);
            return ApplyResult.applied();
        }

        BaselineFilesDTO.FileItem item = fileItem(payload);
        requireSameUid(change.getEntityUid(), item.getFileUid());
        requireSameVersion(change, item.getClientVersion());
        String metadataHash = CloudSyncServiceImpl.metadataHash(item);
        if (stored != null && item.getClientVersion() < valueOrZero(stored.getClientVersion())) {
            return ApplyResult.ignored();
        }
        if (stored != null && item.getClientVersion() == valueOrZero(stored.getClientVersion())) {
            return Objects.equals(stored.getMetadataHash(), metadataHash)
                    && Boolean.TRUE.equals(stored.getIsPresent())
                    ? ApplyResult.ignored()
                    : ApplyResult.conflict("同一文件版本的元数据不同");
        }

        Instant now = Instant.now();
        FmCloudFileIndex target = stored == null ? new FmCloudFileIndex() : stored;
        boolean restored = stored != null
                && (stored.getDeletedAt() != null || Boolean.FALSE.equals(stored.getIsPresent()));
        target.setDeviceId(device.getId());
        target.setGenerationId(generationId);
        target.setFileUid(item.getFileUid());
        target.setLocalFileId(item.getLocalFileId());
        target.setDisplayName(item.getDisplayName());
        target.setExtension(blankToNull(item.getExtension()));
        target.setMimeType(blankToNull(item.getMimeType()));
        target.setCategory(item.getCategory());
        target.setSizeBytes(item.getSizeBytes());
        target.setModifiedAtMillis(item.getModifiedAtMillis());
        target.setDiscoveredAtMillis(item.getDiscoveredAtMillis());
        target.setFirstSeenKind(restored ? "RESTORED" : "INCREMENTAL");
        target.setSourceType(item.getSourceType());
        target.setParentDisplayName(blankToNull(item.getParentDisplayName()));
        target.setIsFavorite(item.getFavorite());
        target.setIsProcessed(item.getProcessed());
        target.setIsPresent(true);
        target.setNote("");
        target.setContentSha256(null);
        target.setMetadataHash(metadataHash);
        target.setClientVersion(item.getClientVersion());
        target.setServerRevision(revision);
        target.setDeletedAt(null);
        target.setLastSyncedAt(now);
        if (stored == null) {
            target.setFirstSyncedAt(now);
            fileMapper.insert(target);
        } else {
            fileMapper.updateById(target);
        }
        return ApplyResult.applied();
    }

    private ApplyResult applyActivity(
            FmClientDevice device,
            String generationId,
            SyncChangesDTO.Change change,
            long revision
    ) {
        Map<String, Object> payload = change.getPayload();
        requireOnlyKeys(payload, ACTIVITY_KEYS);
        String activityUid = requiredString(payload, "activityUid", 36);
        requireSameUid(change.getEntityUid(), activityUid);
        long version = requiredLong(payload, "clientVersion", 1);
        requireSameVersion(change, version);

        FmCloudFileActivity stored = activityMapper.selectOne(
                new LambdaQueryWrapper<FmCloudFileActivity>()
                        .eq(FmCloudFileActivity::getDeviceId, device.getId())
                        .eq(FmCloudFileActivity::getActivityUid, activityUid)
        );
        boolean delete = "DELETE".equals(change.getOperationType());
        if (stored != null && version < valueOrZero(stored.getClientVersion())) {
            return ApplyResult.ignored();
        }
        if (stored != null && version == valueOrZero(stored.getClientVersion())) {
            if (delete && stored.getDeletedAt() != null) return ApplyResult.ignored();
            if (!delete && sameActivityPayload(stored, payload)) {
                return ApplyResult.ignored();
            }
            return ApplyResult.conflict("同一活动版本收到不同变更");
        }
        if (delete) {
            if (stored == null) return ApplyResult.ignored();
            stored.setClientVersion(version);
            stored.setServerRevision(revision);
            stored.setDeletedAt(Instant.now());
            activityMapper.updateById(stored);
            return ApplyResult.applied();
        }

        String fileUid = optionalString(payload, "fileUid", 36);
        if (fileUid != null) {
            requirePayloadUuid(fileUid, "fileUid");
        }
        FmCloudFileIndex file = fileUid == null ? null : findFile(device.getId(), fileUid);
        String action = requiredEnum(payload, "actionType", Set.of(
                "NEW", "MODIFIED", "OPENED", "FAVORITED", "UNFAVORITED", "PROCESSED",
                "RENAMED", "MOVED", "TRASHED", "RESTORED", "PERMANENTLY_DELETED",
                "ARCHIVE_PREVIEWED"
        ));
        String source = requiredEnum(payload, "sourceType", Set.of(
                "QQ", "DOWNLOADS", "DOCUMENTS", "AGENT", "MANUAL", "SCAN", "FILEMATE"
        ));
        FmCloudFileActivity target = stored == null ? new FmCloudFileActivity() : stored;
        target.setDeviceId(device.getId());
        target.setGenerationId(generationId);
        target.setActivityUid(activityUid);
        target.setFileIndexId(file == null ? null : file.getId());
        target.setFileUidSnapshot(fileUid);
        target.setFileNameSnapshot(requiredString(payload, "fileName", 255));
        target.setActionType(action);
        target.setSourceType(source);
        target.setDetail(optionalString(payload, "detail", 500) == null
                ? "" : optionalString(payload, "detail", 500));
        target.setOccurredAtMillis(requiredLong(payload, "occurredAtMillis", Long.MIN_VALUE));
        target.setClientVersion(version);
        target.setServerRevision(revision);
        target.setDeletedAt(null);
        if (stored == null) activityMapper.insert(target); else activityMapper.updateById(target);
        return ApplyResult.applied();
    }

    private ApplyResult applyCategory(
            FmClientDevice device,
            String generationId,
            SyncChangesDTO.Change change,
            long revision
    ) {
        Map<String, Object> payload = change.getPayload();
        boolean delete = "DELETE".equals(change.getOperationType());
        requireOnlyKeys(payload, delete ? CATEGORY_DELETE_KEYS : CATEGORY_KEYS);
        String categoryUid = requiredString(payload, "categoryUid", 36);
        requireSameUid(change.getEntityUid(), categoryUid);
        long version = requiredLong(payload, "clientVersion", 1);
        requireSameVersion(change, version);
        FmCloudVirtualCategory stored = findCategory(device.getId(), categoryUid);
        if (stored != null && version < valueOrZero(stored.getClientVersion())) {
            return ApplyResult.ignored();
        }
        if (stored != null && version == valueOrZero(stored.getClientVersion())) {
            if (delete && stored.getDeletedAt() != null) return ApplyResult.ignored();
            if (!delete && sameCategoryPayload(stored, payload)) {
                return ApplyResult.ignored();
            }
            return ApplyResult.conflict("同一分类版本收到不同变更");
        }
        if (delete) {
            if (stored == null) return ApplyResult.ignored();
            stored.setClientVersion(version);
            stored.setServerRevision(revision);
            stored.setDeletedAt(Instant.now());
            categoryMapper.updateById(stored);
            return ApplyResult.applied();
        }

        String name = requiredString(payload, "name", 120);
        FmCloudVirtualCategory sameName = categoryMapper.selectOne(
                new LambdaQueryWrapper<FmCloudVirtualCategory>()
                        .eq(FmCloudVirtualCategory::getDeviceId, device.getId())
                        .eq(FmCloudVirtualCategory::getName, name)
        );
        if (sameName != null && !Objects.equals(sameName.getCategoryUid(), categoryUid)) {
            return ApplyResult.conflict("同一设备已存在同名分类");
        }
        FmCloudVirtualCategory target = stored == null ? new FmCloudVirtualCategory() : stored;
        target.setDeviceId(device.getId());
        target.setGenerationId(generationId);
        target.setCategoryUid(categoryUid);
        target.setName(name);
        target.setColorToken(optionalString(payload, "colorToken", 32));
        target.setIconToken(optionalString(payload, "iconToken", 32));
        target.setSortOrder(optionalInt(payload, "sortOrder", 0));
        target.setClientVersion(version);
        target.setServerRevision(revision);
        target.setDeletedAt(null);
        if (stored == null) categoryMapper.insert(target); else categoryMapper.updateById(target);
        return ApplyResult.applied();
    }

    private ApplyResult applyCategoryFile(
            FmClientDevice device,
            SyncChangesDTO.Change change,
            long revision
    ) {
        Map<String, Object> payload = change.getPayload();
        requireOnlyKeys(payload, CATEGORY_FILE_KEYS);
        String categoryUid = requiredString(payload, "categoryUid", 36);
        String fileUid = requiredString(payload, "fileUid", 36);
        requirePayloadUuid(categoryUid, "categoryUid");
        requirePayloadUuid(fileUid, "fileUid");
        boolean assigned = requiredBoolean(payload, "assigned");
        if (assigned != "UPSERT".equals(change.getOperationType())) {
            throw new PayloadException(
                    "SYNC_PAYLOAD_INVALID",
                    "operationType 与 assigned 状态不一致"
            );
        }
        long version = requiredLong(payload, "clientVersion", 1);
        requireSameVersion(change, version);

        FmCloudVirtualCategory category = findCategory(device.getId(), categoryUid);
        FmCloudFileIndex file = findFile(device.getId(), fileUid);
        if (category == null || category.getDeletedAt() != null || file == null) {
            return ApplyResult.rejected("SYNC_REFERENCE_NOT_FOUND", "分类或文件索引不存在");
        }
        FmCloudVirtualCategoryFile stored = categoryFileMapper.selectOne(
                new LambdaQueryWrapper<FmCloudVirtualCategoryFile>()
                        .eq(FmCloudVirtualCategoryFile::getRelationUid, change.getEntityUid())
        );
        if (stored == null) {
            stored = categoryFileMapper.selectOne(
                    new LambdaQueryWrapper<FmCloudVirtualCategoryFile>()
                            .eq(FmCloudVirtualCategoryFile::getCategoryId, category.getId())
                            .eq(FmCloudVirtualCategoryFile::getFileIndexId, file.getId())
            );
        }
        if (stored != null
                && (!Objects.equals(stored.getCategoryId(), category.getId())
                || !Objects.equals(stored.getFileIndexId(), file.getId()))) {
            return ApplyResult.conflict("relationUid 已关联其他分类或文件");
        }
        if (stored != null && version < valueOrZero(stored.getClientVersion())) {
            return ApplyResult.ignored();
        }
        if (stored != null && version == valueOrZero(stored.getClientVersion())) {
            return Objects.equals(stored.getIsActive(), assigned)
                    ? ApplyResult.ignored()
                    : ApplyResult.conflict("同一分类关系版本状态不同");
        }

        Instant now = Instant.now();
        FmCloudVirtualCategoryFile target =
                stored == null ? new FmCloudVirtualCategoryFile() : stored;
        target.setCategoryId(category.getId());
        target.setFileIndexId(file.getId());
        target.setRelationUid(change.getEntityUid());
        target.setIsActive(assigned);
        target.setClientVersion(version);
        target.setServerRevision(revision);
        if (assigned) {
            target.setAssignedAt(now);
            target.setRemovedAt(null);
        } else {
            target.setRemovedAt(now);
        }
        if (stored == null) categoryFileMapper.insert(target); else categoryFileMapper.updateById(target);
        return ApplyResult.applied();
    }

    private BaselineFilesDTO.FileItem fileItem(Map<String, Object> payload) {
        BaselineFilesDTO.FileItem item = new BaselineFilesDTO.FileItem();
        item.setFileUid(requiredString(payload, "fileUid", 36));
        item.setLocalFileId(optionalLong(payload, "localFileId"));
        item.setDisplayName(requiredString(payload, "displayName", 255));
        item.setExtension(optionalString(payload, "extension", 24));
        item.setMimeType(optionalString(payload, "mimeType", 160));
        item.setCategory(requiredEnum(payload, "category", Set.of(
                "DOCUMENT", "PDF", "WORD", "EXCEL", "PPT", "TEXT",
                "IMAGE", "VIDEO", "AUDIO", "ARCHIVE", "APK", "CODE", "OTHER"
        )));
        item.setSizeBytes(requiredLong(payload, "sizeBytes", 0));
        item.setModifiedAtMillis(requiredLong(payload, "modifiedAtMillis", Long.MIN_VALUE));
        item.setDiscoveredAtMillis(requiredLong(payload, "discoveredAtMillis", Long.MIN_VALUE));
        item.setSourceType(requiredEnum(payload, "sourceType", Set.of(
                "QQ", "DOWNLOADS", "DOCUMENTS", "MEDIA_STORE", "SAF", "SHIZUKU", "OTHER"
        )));
        item.setParentDisplayName(optionalString(payload, "parentDisplayName", 120));
        item.setFavorite(requiredBoolean(payload, "favorite"));
        item.setProcessed(requiredBoolean(payload, "processed"));
        if (!requiredBoolean(payload, "present")) {
            throw new PayloadException("SYNC_PAYLOAD_INVALID", "UPSERT 的 present 必须为 true");
        }
        item.setClientVersion(requiredLong(payload, "clientVersion", 1));
        return item;
    }

    private FmSyncChangeLog findPrior(
            Long deviceId,
            String generationId,
            SyncChangesDTO.Change change
    ) {
        return changeLogMapper.selectOne(
                new LambdaQueryWrapper<FmSyncChangeLog>()
                        .eq(FmSyncChangeLog::getDeviceId, deviceId)
                        .eq(FmSyncChangeLog::getGenerationId, generationId)
                        .eq(FmSyncChangeLog::getClientChangeId, change.getClientChangeId())
        );
    }

    private boolean sameActivityPayload(
            FmCloudFileActivity stored,
            Map<String, Object> payload
    ) {
        String detail = optionalString(payload, "detail", 500);
        return Objects.equals(stored.getActivityUid(), requiredString(payload, "activityUid", 36))
                && Objects.equals(stored.getFileUidSnapshot(), optionalString(payload, "fileUid", 36))
                && Objects.equals(stored.getFileNameSnapshot(), requiredString(payload, "fileName", 255))
                && Objects.equals(stored.getActionType(), requiredString(payload, "actionType", 32))
                && Objects.equals(stored.getSourceType(), requiredString(payload, "sourceType", 20))
                && Objects.equals(stored.getDetail(), detail == null ? "" : detail)
                && Objects.equals(
                        stored.getOccurredAtMillis(),
                        requiredLong(payload, "occurredAtMillis", Long.MIN_VALUE)
                )
                && stored.getDeletedAt() == null;
    }

    private boolean sameCategoryPayload(
            FmCloudVirtualCategory stored,
            Map<String, Object> payload
    ) {
        return Objects.equals(stored.getCategoryUid(), requiredString(payload, "categoryUid", 36))
                && Objects.equals(stored.getName(), requiredString(payload, "name", 120))
                && Objects.equals(stored.getColorToken(), optionalString(payload, "colorToken", 32))
                && Objects.equals(stored.getIconToken(), optionalString(payload, "iconToken", 32))
                && Objects.equals(stored.getSortOrder(), optionalInt(payload, "sortOrder", 0))
                && stored.getDeletedAt() == null;
    }

    private void verifyDuplicate(FmSyncChangeLog prior, SyncChangesDTO.Change change) {
        boolean matches = prior.getClientSequence() == change.getClientSequence()
                && Objects.equals(prior.getEntityType(), change.getEntityType())
                && Objects.equals(prior.getEntityUid(), change.getEntityUid())
                && Objects.equals(prior.getOperationType(), change.getOperationType())
                && Objects.equals(prior.getPayloadHash(), change.getPayloadHash());
        if (!matches) {
            throw new BusinessException(ApiErrorCode.SYNC_CHANGE_CONFLICT);
        }
    }

    private SyncChangesVO.ResultItem toResult(FmSyncChangeLog log, String message) {
        return SyncChangesVO.ResultItem.builder()
                .clientChangeId(log.getClientChangeId())
                .status(log.getResultStatus())
                .serverRevision(log.getId())
                .errorCode(log.getErrorCode())
                .message(message)
                .build();
    }

    private FmCloudFileIndex findFile(Long deviceId, String fileUid) {
        return fileMapper.selectOne(
                new LambdaQueryWrapper<FmCloudFileIndex>()
                        .eq(FmCloudFileIndex::getDeviceId, deviceId)
                        .eq(FmCloudFileIndex::getFileUid, fileUid)
        );
    }

    private FmCloudVirtualCategory findCategory(Long deviceId, String categoryUid) {
        return categoryMapper.selectOne(
                new LambdaQueryWrapper<FmCloudVirtualCategory>()
                        .eq(FmCloudVirtualCategory::getDeviceId, deviceId)
                        .eq(FmCloudVirtualCategory::getCategoryUid, categoryUid)
        );
    }

    private void requireOnlyKeys(Map<String, Object> payload, Set<String> allowed) {
        if (!allowed.containsAll(payload.keySet())) {
            throw new PayloadException("SYNC_PAYLOAD_INVALID", "同步 payload 包含未允许字段");
        }
    }

    private void requireSameUid(String outer, String inner) {
        requirePayloadUuid(inner, "payload uid");
        if (!Objects.equals(outer, inner)) {
            throw new PayloadException("SYNC_PAYLOAD_INVALID", "entityUid 与 payload 身份不一致");
        }
    }

    private void requirePayloadUuid(String value, String field) {
        try {
            UUID.fromString(value);
        } catch (RuntimeException ex) {
            throw new PayloadException("SYNC_PAYLOAD_INVALID", field + " 必须是 UUID");
        }
    }

    private void requireSameVersion(SyncChangesDTO.Change change, long payloadVersion) {
        if (change.getClientVersion() != payloadVersion) {
            throw new PayloadException("SYNC_PAYLOAD_INVALID", "clientVersion 与 payload 不一致");
        }
    }

    private String requiredEnum(Map<String, Object> payload, String key, Set<String> values) {
        String value = requiredString(payload, key, 64);
        if (!values.contains(value)) {
            throw new PayloadException("SYNC_PAYLOAD_INVALID", key + " 不在允许范围内");
        }
        return value;
    }

    private String requiredString(Map<String, Object> payload, String key, int maxLength) {
        String value = optionalString(payload, key, maxLength);
        if (value == null || value.isBlank()) {
            throw new PayloadException("SYNC_PAYLOAD_INVALID", key + " 不能为空");
        }
        return value;
    }

    private String optionalString(Map<String, Object> payload, String key, int maxLength) {
        Object raw = payload.get(key);
        if (raw == null) return null;
        if (!(raw instanceof String value) || value.length() > maxLength) {
            throw new PayloadException("SYNC_PAYLOAD_INVALID", key + " 类型或长度不合法");
        }
        return value;
    }

    private long requiredLong(Map<String, Object> payload, String key, long minimum) {
        Long value = optionalLong(payload, key);
        if (value == null || value < minimum) {
            throw new PayloadException("SYNC_PAYLOAD_INVALID", key + " 必须是不小于 " + minimum + " 的整数");
        }
        return value;
    }

    private Long optionalLong(Map<String, Object> payload, String key) {
        Object raw = payload.get(key);
        if (raw == null) return null;
        if (!(raw instanceof Number number)) {
            throw new PayloadException("SYNC_PAYLOAD_INVALID", key + " 必须是整数");
        }
        double doubleValue = number.doubleValue();
        long longValue = number.longValue();
        if (!Double.isFinite(doubleValue) || doubleValue != (double) longValue) {
            throw new PayloadException("SYNC_PAYLOAD_INVALID", key + " 必须是整数");
        }
        return longValue;
    }

    private int optionalInt(Map<String, Object> payload, String key, int defaultValue) {
        Long value = optionalLong(payload, key);
        if (value == null) return defaultValue;
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new PayloadException("SYNC_PAYLOAD_INVALID", key + " 超出整数范围");
        }
        return value.intValue();
    }

    private boolean requiredBoolean(Map<String, Object> payload, String key) {
        Object raw = payload.get(key);
        if (!(raw instanceof Boolean value)) {
            throw new PayloadException("SYNC_PAYLOAD_INVALID", key + " 必须是布尔值");
        }
        return value;
    }

    private void requireUuid(String value, String field) {
        try {
            UUID.fromString(value);
        } catch (RuntimeException ex) {
            throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, field + " 必须是 UUID");
        }
    }

    private void requireSupportedPrincipal(String principalType) {
        if (!"ACCOUNT".equals(principalType) && !"GUEST".equals(principalType)) {
            throw new BusinessException(ApiErrorCode.CLOUD_SYNC_ACCOUNT_REQUIRED);
        }
    }

    private long valueOrZero(Long value) {
        return value == null ? 0L : value;
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private record ApplyResult(String status, String errorCode, String message) {
        static ApplyResult applied() {
            return new ApplyResult("APPLIED", null, null);
        }

        static ApplyResult ignored() {
            return new ApplyResult("IGNORED", null, null);
        }

        static ApplyResult conflict(String message) {
            return new ApplyResult("CONFLICT", "SYNC_VERSION_CONFLICT", message);
        }

        static ApplyResult rejected(String code, String message) {
            return new ApplyResult("REJECTED", code, message);
        }
    }

    private static class PayloadException extends RuntimeException {
        private final String code;

        PayloadException(String code, String message) {
            super(message);
            this.code = code;
        }
    }
}
