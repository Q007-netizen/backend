package com.filemate.server.support.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.filemate.server.config.CleanupProperties;
import com.filemate.server.domain.dto.CleanupIntentDTO;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.CleanupTimeBasis;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.FmCloudFileIndexMapper;
import com.filemate.server.service.IDeviceResolutionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 查询 CLEANUP 的可信候选文件。
 *
 * <p>该服务只执行主体/设备隔离和索引筛选，不生成自然语言，也不决定删除目标。</p>
 */
@Service
@RequiredArgsConstructor
public class CleanupCandidateService {

    private static final int HARD_MAX_QUERY_CANDIDATES = 100;
    private static final Map<String, List<String>> CATEGORY_ALIASES = Map.of(
            "image", List.of("IMAGE"),
            "video", List.of("VIDEO"),
            "audio", List.of("AUDIO"),
            "document", List.of("DOCUMENT", "PDF", "WORD", "EXCEL", "PPT", "TEXT")
    );
    private static final Set<String> KNOWN_EXTENSIONS = Set.of(
            "jpg", "jpeg", "png", "gif", "webp", "heic", "pdf", "doc", "docx",
            "xls", "xlsx", "ppt", "pptx", "txt", "md", "json", "csv", "mp4", "mkv",
            "mp3", "flac", "zip", "rar", "7z", "tar", "gz", "apk", "apks", "xapk"
    );

    private final FmCloudFileIndexMapper fileIndexMapper;
    private final IDeviceResolutionService deviceResolutionService;
    private final CleanupProperties cleanupProperties;

    /**
     * 按当前主体的公共设备 ID 查询候选，设备归属由统一设备解析服务确认。
     */
    public List<FmCloudFileIndex> findCandidates(
            CleanupIntentDTO intent,
            String devicePublicId,
            Long principalId,
            String principalType
    ) {
        Long internalDeviceId = deviceResolutionService.resolveOwnedInternalId(
                devicePublicId, principalId, principalType);
        if (internalDeviceId == null) {
            throw new BusinessException(ApiErrorCode.DEVICE_NOT_FOUND);
        }
        return findCandidatesForOwnedDevice(intent, internalDeviceId);
    }

    /** 仅供已完成主体/设备归属解析的内部查询使用。 */
    private List<FmCloudFileIndex> findCandidatesForOwnedDevice(
            CleanupIntentDTO intent, Long internalDeviceId) {
        if (intent == null || internalDeviceId == null) {
            return List.of();
        }
        if ((intent.getDateFrom() != null && intent.getDateFrom() < 0)
                || (intent.getDateTo() != null && intent.getDateTo() < 0)
                || (intent.getDateFrom() != null && intent.getDateTo() != null
                && intent.getDateFrom() > intent.getDateTo())
                || (intent.getMinimumSizeBytes() != null && intent.getMinimumSizeBytes() < 0)) {
            throw new BusinessException(ApiErrorCode.FILE_QUERY_PLAN_INVALID,
                    "清理建议筛选范围无效");
        }
        int limit = Math.max(1, Math.min(
                cleanupProperties.getMaxQueryCandidates(), HARD_MAX_QUERY_CANDIDATES));

        LambdaQueryWrapper<FmCloudFileIndex> query = new LambdaQueryWrapper<>();
        query.eq(FmCloudFileIndex::getDeviceId, internalDeviceId)
                .eq(FmCloudFileIndex::getIsPresent, true)
                .isNull(FmCloudFileIndex::getDeletedAt)
                .isNotNull(FmCloudFileIndex::getFileUid)
                .isNotNull(FmCloudFileIndex::getLocalFileId)
                .gt(FmCloudFileIndex::getLocalFileId, 0L);

        CleanupTimeBasis timeBasis = intent.getTimeBasis() == null
                ? CleanupTimeBasis.MODIFIED_AT : intent.getTimeBasis();
        if (timeBasis == CleanupTimeBasis.DISCOVERED_AT) {
            query.isNotNull(FmCloudFileIndex::getDiscoveredAtMillis);
            applyTimeRange(query, FmCloudFileIndex::getDiscoveredAtMillis,
                    intent.getDateFrom(), intent.getDateTo());
            query.orderByDesc(FmCloudFileIndex::getDiscoveredAtMillis);
        } else {
            query.isNotNull(FmCloudFileIndex::getModifiedAtMillis);
            applyTimeRange(query, FmCloudFileIndex::getModifiedAtMillis,
                    intent.getDateFrom(), intent.getDateTo());
            query.orderByDesc(FmCloudFileIndex::getModifiedAtMillis);
        }

        applyFileType(query, intent.getFileType());
        applyDirectory(query, intent.getDirectory());
        if (intent.getMinimumSizeBytes() != null) {
            query.ge(FmCloudFileIndex::getSizeBytes, intent.getMinimumSizeBytes());
        }

        query.orderByAsc(FmCloudFileIndex::getFileUid)
                .orderByAsc(FmCloudFileIndex::getId)
                .last("LIMIT " + limit);

        return fileIndexMapper.selectList(query).stream()
                .filter(this::hasValidIdentity)
                .limit(limit)
                .toList();
    }

    private void applyTimeRange(
            LambdaQueryWrapper<FmCloudFileIndex> query,
            com.baomidou.mybatisplus.core.toolkit.support.SFunction<FmCloudFileIndex, Long> column,
            Long fromMillis,
            Long toExclusiveMillis
    ) {
        if (fromMillis != null) query.ge(column, fromMillis);
        if (toExclusiveMillis != null) query.lt(column, toExclusiveMillis);
    }

    private void applyFileType(LambdaQueryWrapper<FmCloudFileIndex> query, String rawFileType) {
        if (rawFileType == null || rawFileType.isBlank()) return;
        String normalized = rawFileType.trim().toLowerCase(Locale.ROOT).replaceFirst("^\\.", "");
        List<String> categories = CATEGORY_ALIASES.get(normalized);
        if (categories != null) {
            query.in(FmCloudFileIndex::getCategory, categories);
        } else if (KNOWN_EXTENSIONS.contains(normalized)
                || normalized.matches("[a-z0-9][a-z0-9+_-]{0,23}")) {
            query.eq(FmCloudFileIndex::getExtension, normalized);
        } else {
            query.eq(FmCloudFileIndex::getCategory, normalized.toUpperCase(Locale.ROOT));
        }
    }

    private void applyDirectory(LambdaQueryWrapper<FmCloudFileIndex> query, String directory) {
        if (directory == null || directory.isBlank()) return;
        String value = directory.trim();
        query.and(wrapper -> wrapper
                .like(FmCloudFileIndex::getParentDisplayName, value)
                .or().like(FmCloudFileIndex::getSourceType, value));
    }

    private boolean hasValidIdentity(FmCloudFileIndex file) {
        if (file == null || file.getFileUid() == null || file.getFileUid().isBlank()
                || file.getLocalFileId() == null || file.getLocalFileId() <= 0) {
            return false;
        }
        try {
            UUID.fromString(file.getFileUid());
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
