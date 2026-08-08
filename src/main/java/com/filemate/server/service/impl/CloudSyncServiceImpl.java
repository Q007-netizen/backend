package com.filemate.server.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.filemate.server.domain.dto.BaselineCompleteDTO;
import com.filemate.server.domain.dto.BaselineCategoriesDTO;
import com.filemate.server.domain.dto.BaselineFilesDTO;
import com.filemate.server.domain.dto.BaselineStartDTO;
import com.filemate.server.domain.dto.DeviceRegistrationDTO;
import com.filemate.server.domain.po.FmClientDevice;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.domain.po.FmCloudVirtualCategory;
import com.filemate.server.domain.po.FmCloudVirtualCategoryFile;
import com.filemate.server.domain.po.FmSyncBaselineBatch;
import com.filemate.server.domain.po.FmSyncBaselineSession;
import com.filemate.server.domain.vo.BaselineBatchVO;
import com.filemate.server.domain.vo.DeviceSyncStateVO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.FmClientDeviceMapper;
import com.filemate.server.mapper.FmCloudFileIndexMapper;
import com.filemate.server.mapper.FmCloudVirtualCategoryFileMapper;
import com.filemate.server.mapper.FmCloudVirtualCategoryMapper;
import com.filemate.server.mapper.FmSyncBaselineBatchMapper;
import com.filemate.server.mapper.FmSyncBaselineSessionMapper;
import com.filemate.server.service.ICloudSyncService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
    private final FmCloudVirtualCategoryMapper categoryMapper;
    private final FmCloudVirtualCategoryFileMapper categoryFileMapper;
    private final FmSyncBaselineSessionMapper sessionMapper;
    private final FmSyncBaselineBatchMapper batchMapper;

    @Override
    @Transactional
    public DeviceSyncStateVO registerDevice(
            DeviceRegistrationDTO request,
            Long principalId,
            String principalType
    ) {
        requireSupportedPrincipal(principalType);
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
            if ("ACCOUNT".equals(principalType)) {
                device.setUserId(principalId);
            } else {
                device.setGuestId(principalId);
            }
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
        if (!ownedBy(device, principalId, principalType)) {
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
        requireSupportedPrincipal(principalType);
        FmClientDevice device = findOwnedDevice(deviceId, principalId, principalType, false);
        return toState(device, findSession(device.getId(), device.getCurrentGenerationId(), false));
    }

    /**
     * 开始全量同步。
     */
    @Override
    @Transactional
    public DeviceSyncStateVO startBaseline(
            BaselineStartDTO request,
            Long principalId,
            String principalType
    ) {
        requireSupportedPrincipal(principalType);
        FmClientDevice device = findOwnedDevice(request.getDeviceId(), principalId, principalType, true);// 锁定设备行，避免并发修改
        requireGeneration(device, request.getGenerationId());// 要求设备当前基线一致

        FmSyncBaselineSession session = findSession(device.getId(), request.getGenerationId(), true);
        if (session == null) {
            // 新一轮全量同步只在首次 startBaseline 时清理旧索引。
            // 后续批量上传会复用同一同步会话，不能在每个批次中重复清理。
            fileMapper.delete(
                    new LambdaQueryWrapper<FmCloudFileIndex>()
                            .eq(FmCloudFileIndex::getDeviceId, device.getId())
            );

            session = new FmSyncBaselineSession();
            session.setDeviceId(device.getId());
            session.setGenerationId(request.getGenerationId());
            session.setExpectedFileCount(request.getExpectedFileCount());
            session.setReceivedFileCount(0L);
            session.setExpectedCategoryCount(request.getExpectedCategoryCount());
            session.setReceivedCategoryCount(0L);
            session.setExpectedRelationCount(request.getExpectedRelationCount());
            session.setReceivedRelationCount(0L);
            session.setExpectedDigest(request.getExpectedDigest());
            session.setExpectedCategoryDigest(request.getExpectedCategoryDigest());
            session.setExpectedRelationDigest(request.getExpectedRelationDigest());
            session.setStatus("UPLOADING");
            session.setStartedAt(Instant.now());
            sessionMapper.insert(session);
        } else {
            boolean sameContract = Objects.equals(valueOrZero(session.getExpectedFileCount()), request.getExpectedFileCount())
                    && Objects.equals(valueOrZero(session.getExpectedCategoryCount()), request.getExpectedCategoryCount())
                    && Objects.equals(valueOrZero(session.getExpectedRelationCount()), request.getExpectedRelationCount())
                    && Objects.equals(session.getExpectedDigest(), request.getExpectedDigest())
                    && Objects.equals(session.getExpectedCategoryDigest(), request.getExpectedCategoryDigest())
                    && Objects.equals(session.getExpectedRelationDigest(), request.getExpectedRelationDigest());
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

    /**
     * 上传基线文件。
     */
    @Override
    @Transactional
    public BaselineBatchVO uploadBaselineFiles(
            BaselineFilesDTO request,
            Long principalId,
            String principalType
    ) {
        requireSupportedPrincipal(principalType);
        requireUuid(request.getBatchId(), "batchId");
        FmClientDevice device = findOwnedDevice(request.getDeviceId(), principalId, principalType, true); // 锁定设备行，避免并发修改
        requireGeneration(device, request.getGenerationId()); // 要求设备当前基线一致
        FmSyncBaselineSession session = findSession(device.getId(), request.getGenerationId(), true);// 锁定会话行，避免并发修改
        if (session == null || !"UPLOADING".equals(session.getStatus())) {// 要求会话存在且处于上传中
            throw new BusinessException(ApiErrorCode.SYNC_BASELINE_NOT_STARTED);
        }

        // 检查批次是否已上传过，若已上传过则检查 payloadHash 是否一致，若不一致则报错。
        String payloadHash = batchDigest(request.getFiles());
        FmSyncBaselineBatch priorBatch = batchMapper.selectOne(
                new LambdaQueryWrapper<FmSyncBaselineBatch>()
                        .eq(FmSyncBaselineBatch::getSessionId, session.getId())
                        .eq(FmSyncBaselineBatch::getBatchType, "FILES")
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

        // 先完成本批校验，再一次性查询和写入，避免每个文件各执行一次 SELECT + INSERT/UPDATE。
        List<FmCloudFileIndex> filesToWrite = prepareBaselineFiles(
                device, request.getGenerationId(), request.getFiles());
        if (!filesToWrite.isEmpty()) {
            fileMapper.batchUpsert(filesToWrite);
        }

        FmSyncBaselineBatch batch = new FmSyncBaselineBatch();
        batch.setSessionId(session.getId());
        batch.setBatchId(request.getBatchId());
        batch.setBatchType("FILES");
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
                .receivedCategoryCount(valueOrZero(session.getReceivedCategoryCount()))
                .receivedRelationCount(valueOrZero(session.getReceivedRelationCount()))
                .duplicate(false)
                .build();
    }

    /** Uploads a complete snapshot batch of categories and category-file relations. */
    @Override
    @Transactional
    public BaselineBatchVO uploadBaselineCategories(
            BaselineCategoriesDTO request,
            Long principalId,
            String principalType
    ) {
        requireSupportedPrincipal(principalType);
        requireUuid(request.getBatchId(), "batchId");
        FmClientDevice device = findOwnedDevice(request.getDeviceId(), principalId, principalType, true);
        requireGeneration(device, request.getGenerationId());
        FmSyncBaselineSession session = findSession(device.getId(), request.getGenerationId(), true);
        if (session == null || !"UPLOADING".equals(session.getStatus())) {
            throw new BusinessException(ApiErrorCode.SYNC_BASELINE_NOT_STARTED);
        }

        String payloadHash = categoryBatchDigest(request);
        FmSyncBaselineBatch priorBatch = batchMapper.selectOne(
                new LambdaQueryWrapper<FmSyncBaselineBatch>()
                        .eq(FmSyncBaselineBatch::getSessionId, session.getId())
                        .eq(FmSyncBaselineBatch::getBatchType, "CATEGORIES")
                        .eq(FmSyncBaselineBatch::getBatchId, request.getBatchId())
        );
        if (priorBatch != null) {
            if (!Objects.equals(priorBatch.getPayloadHash(), payloadHash)) {
                throw new BusinessException(ApiErrorCode.SYNC_BATCH_CONFLICT);
            }
            return categoryBatchResult(request.getBatchId(), session, true);
        }

        for (BaselineCategoriesDTO.CategoryItem item : request.getCategories()) {
            upsertBaselineCategory(device, request.getGenerationId(), item);
        }
        for (BaselineCategoriesDTO.RelationItem item : request.getRelations()) {
            upsertBaselineRelation(device, request.getGenerationId(), item);
        }

        FmSyncBaselineBatch batch = new FmSyncBaselineBatch();
        batch.setSessionId(session.getId());
        batch.setBatchId(request.getBatchId());
        batch.setBatchType("CATEGORIES");
        batch.setPayloadHash(payloadHash);
        batch.setItemCount(request.getCategories().size() + request.getRelations().size());
        batchMapper.insert(batch);

        refreshCategoryCounts(session, device.getId(), request.getGenerationId());
        return categoryBatchResult(request.getBatchId(), session, false);
    }

    @Override
    @Transactional
    public DeviceSyncStateVO completeBaseline(
            BaselineCompleteDTO request,
            Long principalId,
            String principalType
    ) {
        requireSupportedPrincipal(principalType);
        FmClientDevice device = findOwnedDevice(request.getDeviceId(), principalId, principalType, true);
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
        validateBaselineCategories(session, device.getId(), currentFiles, request.getGenerationId());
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
        categoryMapper.update(
                null,
                new LambdaUpdateWrapper<FmCloudVirtualCategory>()
                        .eq(FmCloudVirtualCategory::getDeviceId, device.getId())
                        .ne(FmCloudVirtualCategory::getGenerationId, request.getGenerationId())
                        .isNull(FmCloudVirtualCategory::getDeletedAt)
                        .set(FmCloudVirtualCategory::getDeletedAt, now)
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

    private void upsertBaselineCategory(
            FmClientDevice device,
            String generationId,
            BaselineCategoriesDTO.CategoryItem item
    ) {
        requireUuid(item.getCategoryUid(), "categoryUid");
        FmCloudVirtualCategory stored = categoryMapper.selectOne(
                new LambdaQueryWrapper<FmCloudVirtualCategory>()
                        .eq(FmCloudVirtualCategory::getDeviceId, device.getId())
                        .eq(FmCloudVirtualCategory::getCategoryUid, item.getCategoryUid())
        );
        FmCloudVirtualCategory sameName = categoryMapper.selectOne(
                new LambdaQueryWrapper<FmCloudVirtualCategory>()
                        .eq(FmCloudVirtualCategory::getDeviceId, device.getId())
                        .eq(FmCloudVirtualCategory::getName, item.getName())
        );
        if (sameName != null && !Objects.equals(sameName.getCategoryUid(), item.getCategoryUid())) {
            throw new BusinessException(ApiErrorCode.SYNC_BATCH_CONFLICT,
                    "同一设备存在同名但 UID 不同的虚拟分类");
        }
        if (stored != null && valueOrZero(stored.getClientVersion()) > item.getClientVersion()) {
            return;
        }
        FmCloudVirtualCategory target = stored == null ? new FmCloudVirtualCategory() : stored;
        target.setDeviceId(device.getId());
        target.setGenerationId(generationId);
        target.setCategoryUid(item.getCategoryUid());
        target.setName(item.getName());
        target.setColorToken(item.getColorToken());
        target.setIconToken(item.getIconToken());
        target.setSortOrder(item.getSortOrder() == null ? 0 : item.getSortOrder());
        target.setClientVersion(item.getClientVersion());
        target.setServerRevision(0L);
        target.setDeletedAt(null);
        if (stored == null) {
            categoryMapper.insert(target);
        } else {
            categoryMapper.updateById(target);
        }
    }

    private void upsertBaselineRelation(
            FmClientDevice device,
            String generationId,
            BaselineCategoriesDTO.RelationItem item
    ) {
        requireUuid(item.getRelationUid(), "relationUid");
        requireUuid(item.getCategoryUid(), "categoryUid");
        requireUuid(item.getFileUid(), "fileUid");
        FmCloudVirtualCategory category = categoryMapper.selectOne(
                new LambdaQueryWrapper<FmCloudVirtualCategory>()
                        .eq(FmCloudVirtualCategory::getDeviceId, device.getId())
                        .eq(FmCloudVirtualCategory::getGenerationId, generationId)
                        .eq(FmCloudVirtualCategory::getCategoryUid, item.getCategoryUid())
                        .isNull(FmCloudVirtualCategory::getDeletedAt)
        );
        FmCloudFileIndex file = fileMapper.selectOne(
                new LambdaQueryWrapper<FmCloudFileIndex>()
                        .eq(FmCloudFileIndex::getDeviceId, device.getId())
                        .eq(FmCloudFileIndex::getGenerationId, generationId)
                        .eq(FmCloudFileIndex::getFileUid, item.getFileUid())
                        .eq(FmCloudFileIndex::getIsPresent, true)
                        .isNull(FmCloudFileIndex::getDeletedAt)
        );
        if (category == null || file == null) {
            throw new BusinessException(ApiErrorCode.SYNC_BATCH_CONFLICT,
                    "分类关系引用的分类或文件不存在");
        }
        FmCloudVirtualCategoryFile stored = categoryFileMapper.selectOne(
                new LambdaQueryWrapper<FmCloudVirtualCategoryFile>()
                        .eq(FmCloudVirtualCategoryFile::getRelationUid, item.getRelationUid())
        );
        if (stored == null) {
            stored = categoryFileMapper.selectOne(
                    new LambdaQueryWrapper<FmCloudVirtualCategoryFile>()
                            .eq(FmCloudVirtualCategoryFile::getCategoryId, category.getId())
                            .eq(FmCloudVirtualCategoryFile::getFileIndexId, file.getId())
            );
        }
        if (stored != null && valueOrZero(stored.getClientVersion()) > item.getClientVersion()) {
            return;
        }
        FmCloudVirtualCategoryFile target = stored == null ? new FmCloudVirtualCategoryFile() : stored;
        Instant now = Instant.now();
        target.setCategoryId(category.getId());
        target.setFileIndexId(file.getId());
        target.setRelationUid(item.getRelationUid());
        target.setIsActive(item.getAssigned());
        target.setClientVersion(item.getClientVersion());
        target.setServerRevision(0L);
        if (Boolean.TRUE.equals(item.getAssigned())) {
            target.setAssignedAt(now);
            target.setRemovedAt(null);
        } else {
            target.setRemovedAt(now);
        }
        if (stored == null) {
            categoryFileMapper.insert(target);
        } else {
            categoryFileMapper.updateById(target);
        }
    }

    private void refreshCategoryCounts(FmSyncBaselineSession session, Long deviceId, String generationId) {
        long categoryCount = categoryMapper.selectCount(
                new LambdaQueryWrapper<FmCloudVirtualCategory>()
                        .eq(FmCloudVirtualCategory::getDeviceId, deviceId)
                        .eq(FmCloudVirtualCategory::getGenerationId, generationId)
                        .isNull(FmCloudVirtualCategory::getDeletedAt)
        );
        List<Long> categoryIds = categoryMapper.selectList(
                        new LambdaQueryWrapper<FmCloudVirtualCategory>()
                                .eq(FmCloudVirtualCategory::getDeviceId, deviceId)
                                .eq(FmCloudVirtualCategory::getGenerationId, generationId)
                                .isNull(FmCloudVirtualCategory::getDeletedAt))
                .stream().map(FmCloudVirtualCategory::getId).toList();
        long relationCount = categoryIds.isEmpty() ? 0L : categoryFileMapper.selectCount(
                new LambdaQueryWrapper<FmCloudVirtualCategoryFile>()
                        .in(FmCloudVirtualCategoryFile::getCategoryId, categoryIds)
                        .eq(FmCloudVirtualCategoryFile::getIsActive, true)
        );
        session.setReceivedCategoryCount(categoryCount);
        session.setReceivedRelationCount(relationCount);
        sessionMapper.updateById(session);
    }

    private BaselineBatchVO categoryBatchResult(String batchId, FmSyncBaselineSession session, boolean duplicate) {
        return BaselineBatchVO.builder()
                .batchId(batchId)
                .acceptedCount(0)
                .receivedFileCount(valueOrZero(session.getReceivedFileCount()))
                .receivedCategoryCount(valueOrZero(session.getReceivedCategoryCount()))
                .receivedRelationCount(valueOrZero(session.getReceivedRelationCount()))
                .duplicate(duplicate)
                .build();
    }

    private void validateBaselineCategories(
            FmSyncBaselineSession session,
            Long deviceId,
            List<FmCloudFileIndex> currentFiles,
            String generationId
    ) {
        List<FmCloudVirtualCategory> categories = categoryMapper.selectList(
                new LambdaQueryWrapper<FmCloudVirtualCategory>()
                        .eq(FmCloudVirtualCategory::getDeviceId, deviceId)
                        .eq(FmCloudVirtualCategory::getGenerationId, generationId)
                        .isNull(FmCloudVirtualCategory::getDeletedAt)
                        .orderByAsc(FmCloudVirtualCategory::getCategoryUid)
        );
        if (categories.size() != valueOrZero(session.getExpectedCategoryCount())) {
            throw new BusinessException(ApiErrorCode.SYNC_BASELINE_INCOMPLETE, "分类数量不完整");
        }
        if (session.getExpectedCategoryDigest() != null
                && !session.getExpectedCategoryDigest().equals(categoryDigest(categories))) {
            throw new BusinessException(ApiErrorCode.SYNC_BASELINE_INCOMPLETE, "分类摘要校验失败");
        }
        Map<Long, FmCloudVirtualCategory> categoriesById = categories.stream()
                .collect(java.util.stream.Collectors.toMap(FmCloudVirtualCategory::getId, item -> item));
        List<FmCloudVirtualCategoryFile> relations = categoriesById.isEmpty() ? List.of() : categoryFileMapper.selectList(
                new LambdaQueryWrapper<FmCloudVirtualCategoryFile>()
                        .in(FmCloudVirtualCategoryFile::getCategoryId, categoriesById.keySet())
                        .eq(FmCloudVirtualCategoryFile::getIsActive, true)
                        .orderByAsc(FmCloudVirtualCategoryFile::getRelationUid)
        );
        if (relations.size() != valueOrZero(session.getExpectedRelationCount())) {
            throw new BusinessException(ApiErrorCode.SYNC_BASELINE_INCOMPLETE, "分类关系数量不完整");
        }
        if (session.getExpectedRelationDigest() != null) {
            Map<Long, String> fileUidById = currentFiles.stream()
                    .collect(java.util.stream.Collectors.toMap(FmCloudFileIndex::getId, FmCloudFileIndex::getFileUid));
            if (!session.getExpectedRelationDigest().equals(relationDigest(relations, categoriesById, fileUidById))) {
                throw new BusinessException(ApiErrorCode.SYNC_BASELINE_INCOMPLETE, "分类关系摘要校验失败");
            }
        }
    }

    private List<FmCloudFileIndex> prepareBaselineFiles(
            FmClientDevice device,
            String generationId,
            List<BaselineFilesDTO.FileItem> items
    ) {
        List<String> fileUids = items.stream()
                .map(BaselineFilesDTO.FileItem::getFileUid)
                .toList();
        Map<String, FmCloudFileIndex> storedByUid = fileMapper.selectList(
                new LambdaQueryWrapper<FmCloudFileIndex>()
                        .eq(FmCloudFileIndex::getDeviceId, device.getId())
                        .in(FmCloudFileIndex::getFileUid, fileUids)
        ).stream().collect(java.util.stream.Collectors.toMap(
                FmCloudFileIndex::getFileUid,
                file -> file,
                (first, second) -> first,
                HashMap::new
        ));

        Instant now = Instant.now();
        Map<String, FmCloudFileIndex> finalByUid = new HashMap<>();
        for (BaselineFilesDTO.FileItem item : items) {
            requireUuid(item.getFileUid(), "fileUid");
            String calculatedHash = metadataHash(item);
            if (!calculatedHash.equals(item.getMetadataHash())) {
                throw new BusinessException(
                        ApiErrorCode.VALIDATION_ERROR,
                        "文件 " + item.getFileUid() + " 的 metadataHash 不正确"
                );
            }

            FmCloudFileIndex stored = storedByUid.get(item.getFileUid());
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
                continue;
            }

            FmCloudFileIndex target = new FmCloudFileIndex();
            if (stored != null) {
                target.setId(stored.getId());
                target.setFirstSyncedAt(stored.getFirstSyncedAt());
            } else {
                target.setFirstSyncedAt(now);
            }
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

            // 保持同一批中重复 fileUid 的旧逻辑：后一个版本继续覆盖前一个版本。
            storedByUid.put(item.getFileUid(), target);
            finalByUid.put(item.getFileUid(), target);
        }
        return new ArrayList<>(finalByUid.values());
    }

    /**
     * 查找属于指定用户的设备，并可选择锁定行。
     *
     * @param publicId    设备公有 ID
     * @param principalId 用户 ID
     * @param lock        是否锁定行
     * @return 设备实体
     */
    private FmClientDevice findOwnedDevice(
            String publicId,
            Long principalId,
            String principalType,
            boolean lock
    ) {
        requireUuid(publicId, "deviceId");
        LambdaQueryWrapper<FmClientDevice> query = new LambdaQueryWrapper<FmClientDevice>()
                .eq(FmClientDevice::getPublicId, publicId);
        if ("ACCOUNT".equals(principalType)) {
            query.eq(FmClientDevice::getUserId, principalId)
                    .isNull(FmClientDevice::getGuestId);
        } else if ("GUEST".equals(principalType)) {
            query.eq(FmClientDevice::getGuestId, principalId)
                    .isNull(FmClientDevice::getUserId);
        } else {
            throw new BusinessException(ApiErrorCode.CLOUD_SYNC_ACCOUNT_REQUIRED);
        }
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

    private void requireSupportedPrincipal(String principalType) {
        if (!"ACCOUNT".equals(principalType) && !"GUEST".equals(principalType)) {
            throw new BusinessException(ApiErrorCode.CLOUD_SYNC_ACCOUNT_REQUIRED);
        }
    }

    private boolean ownedBy(FmClientDevice device, Long principalId, String principalType) {
        if ("ACCOUNT".equals(principalType)) {
            return Objects.equals(device.getUserId(), principalId) && device.getGuestId() == null;
        }
        if ("GUEST".equals(principalType)) {
            return Objects.equals(device.getGuestId(), principalId) && device.getUserId() == null;
        }
        return false;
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
                .expectedCategoryCount(session == null ? 0L : valueOrZero(session.getExpectedCategoryCount()))
                .receivedCategoryCount(session == null ? 0L : valueOrZero(session.getReceivedCategoryCount()))
                .expectedRelationCount(session == null ? 0L : valueOrZero(session.getExpectedRelationCount()))
                .receivedRelationCount(session == null ? 0L : valueOrZero(session.getReceivedRelationCount()))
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

    private static String categoryBatchDigest(BaselineCategoriesDTO request) {
        StringBuilder value = new StringBuilder();
        request.getCategories().stream()
                .sorted(Comparator.comparing(BaselineCategoriesDTO.CategoryItem::getCategoryUid))
                .forEach(item -> value.append("C:").append(item.getCategoryUid()).append(':')
                        .append(canonicalField(item.getName()))
                        .append(canonicalField(item.getColorToken()))
                        .append(canonicalField(item.getIconToken()))
                        .append(canonicalField(item.getSortOrder()))
                        .append(':').append(item.getClientVersion()).append('\n'));
        request.getRelations().stream()
                .sorted(Comparator.comparing(BaselineCategoriesDTO.RelationItem::getRelationUid))
                .forEach(item -> value.append("R:").append(item.getRelationUid()).append(':')
                        .append(item.getCategoryUid()).append(':').append(item.getFileUid())
                        .append(':').append(item.getAssigned()).append(':').append(item.getClientVersion()).append('\n'));
        return sha256(value.toString());
    }

    private static String categoryDigest(List<FmCloudVirtualCategory> categories) {
        StringBuilder value = new StringBuilder();
        categories.stream()
                .sorted(Comparator.comparing(FmCloudVirtualCategory::getCategoryUid))
                .forEach(item -> value.append(item.getCategoryUid()).append(':')
                        .append(canonicalField(item.getName()))
                        .append(canonicalField(item.getColorToken()))
                        .append(canonicalField(item.getIconToken()))
                        .append(canonicalField(item.getSortOrder()))
                        .append(':').append(valueOrZero(item.getClientVersion())).append('\n'));
        return sha256(value.toString());
    }

    private static String relationDigest(
            List<FmCloudVirtualCategoryFile> relations,
            Map<Long, FmCloudVirtualCategory> categoriesById,
            Map<Long, String> fileUidById
    ) {
        StringBuilder value = new StringBuilder();
        relations.stream()
                .sorted(Comparator.comparing(FmCloudVirtualCategoryFile::getRelationUid))
                .forEach(item -> value.append(item.getRelationUid()).append(':')
                        .append(categoriesById.get(item.getCategoryId()).getCategoryUid()).append(':')
                        .append(fileUidById.get(item.getFileIndexId())).append(':')
                        .append(item.getIsActive()).append(':')
                        .append(valueOrZero(item.getClientVersion())).append('\n'));
        return sha256(value.toString());
    }

    private static String canonicalField(Object value) {
        if (value == null) {
            return "-1:|";
        }
        String text = String.valueOf(value);
        return text.length() + ":" + text + "|";
    }

    private static long valueOrZero(Long value) {
        return value == null ? 0L : value;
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
