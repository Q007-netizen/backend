package com.filemate.server.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.filemate.server.domain.dto.BaselineCompleteDTO;
import com.filemate.server.domain.dto.BaselineFilesDTO;
import com.filemate.server.domain.dto.BaselineStartDTO;
import com.filemate.server.domain.dto.DeviceRegistrationDTO;
import com.filemate.server.domain.po.FmClientDevice;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.domain.po.FmSyncBaselineBatch;
import com.filemate.server.domain.po.FmSyncBaselineSession;
import com.filemate.server.domain.vo.BaselineBatchVO;
import com.filemate.server.domain.vo.DeviceSyncStateVO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.FmClientDeviceMapper;
import com.filemate.server.mapper.FmCloudFileIndexMapper;
import com.filemate.server.mapper.FmSyncBaselineBatchMapper;
import com.filemate.server.mapper.FmSyncBaselineSessionMapper;
import com.filemate.server.service.ICloudSyncService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Room 文件元数据到 MySQL 云端索引的首轮同步服务。
 *
 * <p>这里仅接收 Agent 查询需要的脱敏元数据，不接收 URI、绝对路径、文件正文或备注。</p>
 */
@Service
@RequiredArgsConstructor
public class CloudSyncServiceImpl implements ICloudSyncService {

    private final FmClientDeviceMapper deviceMapper;
    private final FmCloudFileIndexMapper fileMapper;
    private final FmSyncBaselineSessionMapper sessionMapper;
    private final FmSyncBaselineBatchMapper batchMapper;

    @Override
    @Transactional
    public DeviceSyncStateVO registerDevice(
            DeviceRegistrationDTO request,
            Long principalId,
            String principalType
    ) {
        requireAccount(principalType);
        requireUuid(request.getDeviceId(), "deviceId");
        requireUuid(request.getGenerationId(), "generationId");

        FmClientDevice device = deviceMapper.selectOne(
                new LambdaQueryWrapper<FmClientDevice>()
                        .eq(FmClientDevice::getPublicId, request.getDeviceId())
                        .last("FOR UPDATE")
        );
        if (device == null) {
            device = new FmClientDevice();
            device.setPublicId(request.getDeviceId());
            device.setUserId(principalId);
            device.setDeviceName(request.getDeviceName());
            device.setPlatform("ANDROID");
            device.setAppVersion(request.getAppVersion());
            device.setCurrentGenerationId(request.getGenerationId());
            device.setBaselineStatus("NOT_STARTED");
            device.setLastClientSequence(0L);
            device.setLastServerRevision(0L);
            device.setSyncEnabled(true);
            deviceMapper.insert(device);
            return toState(device, null);
        }
        if (!Objects.equals(device.getUserId(), principalId) || device.getGuestId() != null) {
            // 不暴露设备究竟属于哪个账号。
            throw new BusinessException(ApiErrorCode.DEVICE_NOT_FOUND);
        }
        if (device.getRevokedAt() != null || Boolean.FALSE.equals(device.getSyncEnabled())) {
            throw new BusinessException(ApiErrorCode.DEVICE_REVOKED);
        }

        if (!Objects.equals(device.getCurrentGenerationId(), request.getGenerationId())) {
            // 新代次先建立新基线，旧代次要等 complete 成功后才会被标记为缺失。
            device.setCurrentGenerationId(request.getGenerationId());
            device.setBaselineStatus("NOT_STARTED");
            device.setBaselineCompletedAt(null);
            device.setLastClientSequence(0L);
        }
        device.setDeviceName(request.getDeviceName());
        device.setAppVersion(request.getAppVersion());
        deviceMapper.updateById(device);
        return toState(device, findSession(device.getId(), device.getCurrentGenerationId(), false));
    }

    @Override
    public DeviceSyncStateVO getSyncState(String deviceId, Long principalId, String principalType) {
        requireAccount(principalType);
        FmClientDevice device = findOwnedDevice(deviceId, principalId, false);
        return toState(device, findSession(device.getId(), device.getCurrentGenerationId(), false));
    }

    @Override
    @Transactional
    public DeviceSyncStateVO startBaseline(
            BaselineStartDTO request,
            Long principalId,
            String principalType
    ) {
        requireAccount(principalType);
        FmClientDevice device = findOwnedDevice(request.getDeviceId(), principalId, true);
        requireGeneration(device, request.getGenerationId());

        FmSyncBaselineSession session = findSession(device.getId(), request.getGenerationId(), true);
        if (session == null) {
            session = new FmSyncBaselineSession();
            session.setDeviceId(device.getId());
            session.setGenerationId(request.getGenerationId());
            session.setExpectedFileCount(request.getExpectedFileCount());
            session.setReceivedFileCount(0L);
            session.setExpectedDigest(request.getExpectedDigest());
            session.setStatus("UPLOADING");
            session.setStartedAt(Instant.now());
            sessionMapper.insert(session);
        } else {
            boolean sameContract = session.getExpectedFileCount() == request.getExpectedFileCount()
                    && Objects.equals(session.getExpectedDigest(), request.getExpectedDigest());
            if (!sameContract) {
                throw new BusinessException(
                        ApiErrorCode.SYNC_BATCH_CONFLICT,
                        "已开始的基线与本次文件数量或摘要不一致"
                );
            }
            if (!"COMPLETED".equals(session.getStatus())) {
                session.setStatus("UPLOADING");
                sessionMapper.updateById(session);
            }
        }

        if (!"COMPLETED".equals(session.getStatus())) {
            device.setBaselineStatus("UPLOADING");
            deviceMapper.updateById(device);
        }
        return toState(device, session);
    }

    @Override
    @Transactional
    public BaselineBatchVO uploadBaselineFiles(
            BaselineFilesDTO request,
            Long principalId,
            String principalType
    ) {
        requireAccount(principalType);
        requireUuid(request.getBatchId(), "batchId");
        FmClientDevice device = findOwnedDevice(request.getDeviceId(), principalId, true);
        requireGeneration(device, request.getGenerationId());
        FmSyncBaselineSession session = findSession(device.getId(), request.getGenerationId(), true);
        if (session == null || !"UPLOADING".equals(session.getStatus())) {
            throw new BusinessException(ApiErrorCode.SYNC_BASELINE_NOT_STARTED);
        }

        String payloadHash = batchDigest(request.getFiles());
        FmSyncBaselineBatch priorBatch = batchMapper.selectOne(
                new LambdaQueryWrapper<FmSyncBaselineBatch>()
                        .eq(FmSyncBaselineBatch::getSessionId, session.getId())
                        .eq(FmSyncBaselineBatch::getBatchId, request.getBatchId())
        );
        if (priorBatch != null) {
            if (!Objects.equals(priorBatch.getPayloadHash(), payloadHash)) {
                throw new BusinessException(ApiErrorCode.SYNC_BATCH_CONFLICT);
            }
            return BaselineBatchVO.builder()
                    .batchId(request.getBatchId())
                    .acceptedCount(priorBatch.getItemCount())
                    .receivedFileCount(session.getReceivedFileCount())
                    .duplicate(true)
                    .build();
        }

        for (BaselineFilesDTO.FileItem item : request.getFiles()) {
            requireUuid(item.getFileUid(), "fileUid");
            String calculatedHash = metadataHash(item);
            if (!calculatedHash.equals(item.getMetadataHash())) {
                throw new BusinessException(
                        ApiErrorCode.VALIDATION_ERROR,
                        "文件 " + item.getFileUid() + " 的 metadataHash 不正确"
                );
            }
            upsertBaselineFile(device, request.getGenerationId(), item);
        }

        FmSyncBaselineBatch batch = new FmSyncBaselineBatch();
        batch.setSessionId(session.getId());
        batch.setBatchId(request.getBatchId());
        batch.setPayloadHash(payloadHash);
        batch.setItemCount(request.getFiles().size());
        batchMapper.insert(batch);

        long receivedCount = fileMapper.selectCount(
                new LambdaQueryWrapper<FmCloudFileIndex>()
                        .eq(FmCloudFileIndex::getDeviceId, device.getId())
                        .eq(FmCloudFileIndex::getGenerationId, request.getGenerationId())
                        .eq(FmCloudFileIndex::getIsPresent, true)
                        .isNull(FmCloudFileIndex::getDeletedAt)
        );
        session.setReceivedFileCount(receivedCount);
        sessionMapper.updateById(session);

        return BaselineBatchVO.builder()
                .batchId(request.getBatchId())
                .acceptedCount(request.getFiles().size())
                .receivedFileCount(receivedCount)
                .duplicate(false)
                .build();
    }

    @Override
    @Transactional
    public DeviceSyncStateVO completeBaseline(
            BaselineCompleteDTO request,
            Long principalId,
            String principalType
    ) {
        requireAccount(principalType);
        FmClientDevice device = findOwnedDevice(request.getDeviceId(), principalId, true);
        requireGeneration(device, request.getGenerationId());
        FmSyncBaselineSession session = findSession(device.getId(), request.getGenerationId(), true);
        if (session == null) {
            throw new BusinessException(ApiErrorCode.SYNC_BASELINE_NOT_STARTED);
        }
        if ("COMPLETED".equals(session.getStatus())) {
            return toState(device, session);
        }

        List<FmCloudFileIndex> currentFiles = fileMapper.selectList(
                new LambdaQueryWrapper<FmCloudFileIndex>()
                        .eq(FmCloudFileIndex::getDeviceId, device.getId())
                        .eq(FmCloudFileIndex::getGenerationId, request.getGenerationId())
                        .eq(FmCloudFileIndex::getIsPresent, true)
                        .isNull(FmCloudFileIndex::getDeletedAt)
                        .orderByAsc(FmCloudFileIndex::getFileUid)
        );
        if (currentFiles.size() != session.getExpectedFileCount()) {
            throw new BusinessException(
                    ApiErrorCode.SYNC_BASELINE_INCOMPLETE,
                    "服务端已接收 " + currentFiles.size() + " 个文件，预期 "
                            + session.getExpectedFileCount() + " 个"
            );
        }
        if (session.getExpectedDigest() != null
                && !session.getExpectedDigest().equals(indexDigest(currentFiles))) {
            throw new BusinessException(ApiErrorCode.SYNC_BASELINE_INCOMPLETE, "基线摘要校验失败");
        }

        Instant now = Instant.now();
        // 只有完整基线通过校验后，才把上一代次未出现的文件标记为墓碑。
        fileMapper.update(
                null,
                new LambdaUpdateWrapper<FmCloudFileIndex>()
                        .eq(FmCloudFileIndex::getDeviceId, device.getId())
                        .ne(FmCloudFileIndex::getGenerationId, request.getGenerationId())
                        .eq(FmCloudFileIndex::getIsPresent, true)
                        .set(FmCloudFileIndex::getIsPresent, false)
                        .set(FmCloudFileIndex::getDeletedAt, now)
                        .set(FmCloudFileIndex::getLastSyncedAt, now)
        );

        session.setReceivedFileCount((long) currentFiles.size());
        session.setStatus("COMPLETED");
        session.setCompletedAt(now);
        sessionMapper.updateById(session);

        device.setBaselineStatus("COMPLETED");
        device.setBaselineCompletedAt(now);
        device.setLastSyncAt(now);
        deviceMapper.updateById(device);
        return toState(device, session);
    }

    private void upsertBaselineFile(
            FmClientDevice device,
            String generationId,
            BaselineFilesDTO.FileItem item
    ) {
        FmCloudFileIndex stored = fileMapper.selectOne(
                new LambdaQueryWrapper<FmCloudFileIndex>()
                        .eq(FmCloudFileIndex::getDeviceId, device.getId())
                        .eq(FmCloudFileIndex::getFileUid, item.getFileUid())
        );
        if (stored != null
                && Objects.equals(stored.getGenerationId(), generationId)
                && stored.getClientVersion() != null
                && stored.getClientVersion() == item.getClientVersion()
                && !Objects.equals(stored.getMetadataHash(), item.getMetadataHash())) {
            throw new BusinessException(ApiErrorCode.SYNC_FILE_CONFLICT);
        }
        if (stored != null
                && Objects.equals(stored.getGenerationId(), generationId)
                && stored.getClientVersion() != null
                && stored.getClientVersion() > item.getClientVersion()) {
            return;
        }

        Instant now = Instant.now();
        FmCloudFileIndex target = stored == null ? new FmCloudFileIndex() : stored;
        target.setDeviceId(device.getId());
        target.setGenerationId(generationId);
        target.setFileUid(item.getFileUid());
        target.setLocalFileId(item.getLocalFileId());
        target.setDisplayName(item.getDisplayName());
        target.setExtension(item.getExtension());
        target.setMimeType(item.getMimeType());
        target.setCategory(item.getCategory());
        target.setSizeBytes(item.getSizeBytes());
        target.setModifiedAtMillis(item.getModifiedAtMillis());
        target.setDiscoveredAtMillis(item.getDiscoveredAtMillis());
        target.setFirstSeenKind("BASELINE");
        target.setSourceType(item.getSourceType());
        target.setParentDisplayName(item.getParentDisplayName());
        target.setIsFavorite(item.getFavorite());
        target.setIsProcessed(item.getProcessed());
        target.setIsPresent(true);
        target.setNote("");
        target.setContentSha256(null);
        target.setMetadataHash(item.getMetadataHash());
        target.setClientVersion(item.getClientVersion());
        target.setServerRevision(0L);
        target.setDeletedAt(null);
        target.setLastSyncedAt(now);
        if (stored == null) {
            target.setFirstSyncedAt(now);
            fileMapper.insert(target);
        } else {
            fileMapper.updateById(target);
        }
    }

    private FmClientDevice findOwnedDevice(String publicId, Long principalId, boolean lock) {
        requireUuid(publicId, "deviceId");
        LambdaQueryWrapper<FmClientDevice> query = new LambdaQueryWrapper<FmClientDevice>()
                .eq(FmClientDevice::getPublicId, publicId)
                .eq(FmClientDevice::getUserId, principalId)
                .isNull(FmClientDevice::getGuestId);
        if (lock) {
            query.last("FOR UPDATE");
        }
        FmClientDevice device = deviceMapper.selectOne(query);
        if (device == null) {
            throw new BusinessException(ApiErrorCode.DEVICE_NOT_FOUND);
        }
        if (device.getRevokedAt() != null || Boolean.FALSE.equals(device.getSyncEnabled())) {
            throw new BusinessException(ApiErrorCode.DEVICE_REVOKED);
        }
        return device;
    }

    private FmSyncBaselineSession findSession(Long deviceId, String generationId, boolean lock) {
        LambdaQueryWrapper<FmSyncBaselineSession> query =
                new LambdaQueryWrapper<FmSyncBaselineSession>()
                        .eq(FmSyncBaselineSession::getDeviceId, deviceId)
                        .eq(FmSyncBaselineSession::getGenerationId, generationId);
        if (lock) {
            query.last("FOR UPDATE");
        }
        return sessionMapper.selectOne(query);
    }

    private void requireGeneration(FmClientDevice device, String generationId) {
        requireUuid(generationId, "generationId");
        if (!Objects.equals(device.getCurrentGenerationId(), generationId)) {
            throw new BusinessException(ApiErrorCode.SYNC_GENERATION_MISMATCH);
        }
    }

    private void requireAccount(String principalType) {
        if (!"ACCOUNT".equals(principalType)) {
            throw new BusinessException(ApiErrorCode.CLOUD_SYNC_ACCOUNT_REQUIRED);
        }
    }

    private void requireUuid(String value, String fieldName) {
        try {
            UUID.fromString(value);
        } catch (RuntimeException ex) {
            throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, fieldName + " 必须是 UUID");
        }
    }

    private DeviceSyncStateVO toState(FmClientDevice device, FmSyncBaselineSession session) {
        return DeviceSyncStateVO.builder()
                .deviceId(device.getPublicId())
                .generationId(device.getCurrentGenerationId())
                .baselineStatus(device.getBaselineStatus())
                .expectedFileCount(session == null ? 0L : session.getExpectedFileCount())
                .receivedFileCount(session == null ? 0L : session.getReceivedFileCount())
                .lastClientSequence(device.getLastClientSequence() == null ? 0L : device.getLastClientSequence())
                .lastServerRevision(device.getLastServerRevision() == null ? 0L : device.getLastServerRevision())
                .lastSyncAt(device.getLastSyncAt())
                .build();
    }

    /**
     * Java 与 Android 共用的长度前缀格式，避免空值、分隔符和文件名内容造成哈希歧义。
     */
    public static String metadataHash(BaselineFilesDTO.FileItem item) {
        String canonical = canonicalField(item.getFileUid())
                + canonicalField(item.getLocalFileId())
                + canonicalField(item.getDisplayName())
                + canonicalField(item.getExtension())
                + canonicalField(item.getMimeType())
                + canonicalField(item.getCategory())
                + canonicalField(item.getSizeBytes())
                + canonicalField(item.getModifiedAtMillis())
                + canonicalField(item.getDiscoveredAtMillis())
                + canonicalField(item.getSourceType())
                + canonicalField(item.getParentDisplayName())
                + canonicalField(item.getFavorite())
                + canonicalField(item.getProcessed())
                + canonicalField(item.getClientVersion());
        return sha256(canonical);
    }

    private static String batchDigest(List<BaselineFilesDTO.FileItem> items) {
        StringBuilder value = new StringBuilder();
        items.stream()
                .sorted(Comparator.comparing(BaselineFilesDTO.FileItem::getFileUid))
                .forEach(item -> value.append(item.getFileUid())
                        .append(':')
                        .append(item.getMetadataHash())
                        .append('\n'));
        return sha256(value.toString());
    }

    private static String indexDigest(List<FmCloudFileIndex> files) {
        StringBuilder value = new StringBuilder();
        files.stream()
                .sorted(Comparator.comparing(FmCloudFileIndex::getFileUid))
                .forEach(file -> value.append(file.getFileUid())
                        .append(':')
                        .append(file.getMetadataHash())
                        .append('\n'));
        return sha256(value.toString());
    }

    private static String canonicalField(Object value) {
        if (value == null) {
            return "-1:|";
        }
        String text = String.valueOf(value);
        return text.length() + ":" + text + "|";
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }
}
