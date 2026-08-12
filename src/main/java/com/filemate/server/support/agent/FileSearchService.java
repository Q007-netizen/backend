package com.filemate.server.support.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.filemate.server.domain.dto.FileSearchParams;
import com.filemate.server.domain.dto.OperationIntentDTO;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.FileQuerySortDirection;
import com.filemate.server.enums.FileQuerySortField;
import com.filemate.server.enums.FileQueryTimeField;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.FmCloudFileIndexMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.zone.ZoneRulesException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class FileSearchService {

    private final FmCloudFileIndexMapper fileIndexMapper;

    // 已知的文件扩展名
    private static final Set<String> KNOWN_EXTENSIONS = Set.of(
            "jpg", "png", "gif",
            "pdf", "doc", "docx",
            "xls", "xlsx",
            "ppt", "pptx",
            "txt", "mp4", "mkv",
            "mp3", "flac", "zip", "rar",
            "apk", "java", "py"
    );

    // 文件类型别名映射，例如 image → IMAGE，video → VIDEO，document → DOCUMENT/PDF/WORD/EXCEL/PPT/TEXT
    private static final Map<String, List<String>> CATEGORY_ALIASES = Map.of(
            "image", List.of("IMAGE"),
            "video", List.of("VIDEO"),
            "audio", List.of("AUDIO"),
            "document", List.of("DOCUMENT", "PDF", "WORD", "EXCEL", "PPT", "TEXT")
    );
    /**
     * 根据搜索参数在指定设备的文件索引中查询。
     *
     * @param params   大模型提取的搜索参数
     * @param deviceId 客户端当前设备 ID
     * @return 匹配的文件列表，最多 50 条
     */
    public List<FmCloudFileIndex> searchForFind(FileSearchParams params, Long deviceId) {
        return searchForFind(params, deviceId, null);
    }

    public List<FmCloudFileIndex> searchForFind(
            FileSearchParams params,
            Long deviceId,
            String timezone
    ) {
        if (params != null && params.getLimit() != null
                && (params.getLimit() < 1
                || params.getLimit() > FileSearchIntentValidator.MAX_FIND_LIMIT)) {
            throw validationError("FIND limit 必须在 1 到 50 之间");
        }
        int resultLimit = params != null && params.getLimit() != null
                ? params.getLimit() : FileSearchIntentValidator.MAX_FIND_LIMIT;
        return search(params, deviceId, resultLimit, timezone);
    }

    public List<FmCloudFileIndex> searchForOperation(
            OperationIntentDTO params,
            Long deviceId
    ) {
        return searchForOperation(params, deviceId, null);
    }

    public List<FmCloudFileIndex> searchForOperation(
            OperationIntentDTO params,
            Long deviceId,
            String timezone
    ) {
        if (params != null && params.getLimit() != null
                && (params.getLimit() < 1
                || params.getLimit() > FileSearchIntentValidator.MAX_OPERATION_LIMIT)) {
            throw validationError("操作型文件查询 limit 必须在 1 到 30 之间");
        }
        int resultLimit = params != null && params.getLimit() != null
                ? params.getLimit() : OperationTargetResolver.MAX_TARGET_COUNT + 1;
        return search(params, deviceId, resultLimit, timezone);
    }

    private List<FmCloudFileIndex> search(
            FileSearchParams params,
            Long deviceId,
            int resultLimit,
            String timezone
    ) {
        if (params == null || deviceId == null) {
            return Collections.emptyList();
        }

        LocalDate dateFrom = parseDate(params.getDateFrom(), "dateFrom");
        LocalDate dateTo = parseDate(params.getDateTo(), "dateTo");
        if (dateFrom != null && dateTo != null && dateFrom.isAfter(dateTo)) {
            throw validationError("dateFrom 不能晚于 dateTo");
        }
        if (params.getSizeMin() != null && params.getSizeMin() < 0) {
            throw validationError("sizeMin 不能小于 0");
        }
        if (params.getSizeMax() != null && params.getSizeMax() < 0) {
            throw validationError("sizeMax 不能小于 0");
        }
        if (params.getSizeMin() != null && params.getSizeMax() != null
                && params.getSizeMin().compareTo(params.getSizeMax()) > 0) {
            throw validationError("sizeMin 不能大于 sizeMax");
        }

        LambdaQueryWrapper<FmCloudFileIndex> q = new LambdaQueryWrapper<>();
        q.eq(FmCloudFileIndex::getDeviceId, deviceId)
         .isNull(FmCloudFileIndex::getDeletedAt)
         .eq(FmCloudFileIndex::getIsPresent, true);

        // keywords → file name or containing folder name
        List<String> keywords = params.getKeywords() == null
                ? List.of()
                : params.getKeywords().stream()
                        .filter(Objects::nonNull)
                        .map(String::trim)
                        .filter(keyword -> !keyword.isEmpty())
                        .distinct()
                        .toList();
        if (!keywords.isEmpty()) {
            q.and(w -> {
                for (String kw : keywords) {
                    w.or(nested -> nested
                            .like(FmCloudFileIndex::getDisplayName, kw)
                            .or()
                            .like(FmCloudFileIndex::getParentDisplayName, kw));
                }
            });
        }

        ZoneId dateZone = resolveZone(timezone);
        FileQueryTimeField timeField = params.getTimeField() == null
                ? FileQueryTimeField.MODIFIED_AT : params.getTimeField();

        // dateFrom/dateTo 根据 timeField 映射到修改时间或索引发现时间。
        if (params.getDateFrom() != null) {
            long fromMillis = toMillisStart(dateFrom, dateZone);
            if (timeField == FileQueryTimeField.DISCOVERED_AT) {
                q.ge(FmCloudFileIndex::getDiscoveredAtMillis, fromMillis);
            } else {
                q.ge(FmCloudFileIndex::getModifiedAtMillis, fromMillis);
            }
        }
        if (params.getDateTo() != null) {
            long toExclusiveMillis = toMillisStart(dateTo.plusDays(1), dateZone);
            if (timeField == FileQueryTimeField.DISCOVERED_AT) {
                q.lt(FmCloudFileIndex::getDiscoveredAtMillis, toExclusiveMillis);
            } else {
                q.lt(FmCloudFileIndex::getModifiedAtMillis, toExclusiveMillis);
            }
        }

        // fileType → category IN (...)
        String fileType = params.getFileType();

        if (fileType != null && !fileType.isBlank()) {
            String normalized = fileType.trim()
                    .toLowerCase()
                    .replaceFirst("^\\.", "");

            if (CATEGORY_ALIASES.containsKey(normalized)) {
                // image、video、document 等分类别名
                q.in(
                        FmCloudFileIndex::getCategory,
                        CATEGORY_ALIASES.get(normalized)
                );
            } else if (isExtension(normalized)) {
                // jpeg、webp、heic、csv、md、json 等任意扩展名
                q.eq(FmCloudFileIndex::getExtension, normalized);
            } else {
                // 明确的数据库分类，例如 PDF、WORD、IMAGE
                q.eq(
                        FmCloudFileIndex::getCategory,
                        normalized.toUpperCase()
                );
            }
        }

        // directory → parent_display_name 或 source_type
        String directory = params.getDirectory() == null
                ? null
                : params.getDirectory().trim();
        if (directory != null && !directory.isEmpty()) {
            q.and(w -> w
                    .like(FmCloudFileIndex::getParentDisplayName, directory)
                    .or().like(FmCloudFileIndex::getSourceType, directory));
        }

        boolean blankKeywordInput = params.getKeywords() != null
                && !params.getKeywords().isEmpty()
                && keywords.isEmpty();
        boolean blankDirectoryInput = params.getDirectory() != null
                && directory != null
                && directory.isEmpty();
        boolean hasOtherFilter = !keywords.isEmpty()
                || (directory != null && !directory.isEmpty())
                || dateFrom != null
                || dateTo != null
                || (params.getFileType() != null && !params.getFileType().isBlank())
                || params.getSizeMin() != null
                || params.getSizeMax() != null;
        if ((blankKeywordInput || blankDirectoryInput) && !hasOtherFilter) {
            return Collections.emptyList();
        }

        // size range
        if (params.getSizeMin() != null) {
            q.ge(FmCloudFileIndex::getSizeBytes, params.getSizeMin());
        }
        if (params.getSizeMax() != null) {
            q.le(FmCloudFileIndex::getSizeBytes, params.getSizeMax());
        }

        applyOrdering(q, params.getSortField(), params.getSortDirection());
        q.orderByAsc(FmCloudFileIndex::getId);
        q.last("LIMIT " + resultLimit);
        return fileIndexMapper.selectList(q);
    }

    private void applyOrdering(
            LambdaQueryWrapper<FmCloudFileIndex> query,
            FileQuerySortField rawField,
            FileQuerySortDirection rawDirection
    ) {
        FileQuerySortField field = rawField == null
                ? FileQuerySortField.MODIFIED_AT : rawField;
        boolean ascending = rawDirection == FileQuerySortDirection.ASC;
        switch (field) {
            case MODIFIED_AT -> query.orderBy(
                    true, ascending, FmCloudFileIndex::getModifiedAtMillis);
            case DISCOVERED_AT -> query.orderBy(
                    true, ascending, FmCloudFileIndex::getDiscoveredAtMillis);
            case SIZE -> query.orderBy(
                    true, ascending, FmCloudFileIndex::getSizeBytes);
            case NAME -> query.orderBy(
                    true, ascending, FmCloudFileIndex::getDisplayName);
        }
    }

    // ===== 内部方法 =====

    /** 日期 → 指定客户端时区当天 00:00:00 的 Unix 毫秒。 */
    private long toMillisStart(LocalDate date, ZoneId zoneId) {
        return date.atStartOfDay(zoneId).toInstant().toEpochMilli();
    }

    private ZoneId resolveZone(String timezone) {
        String value = timezone == null || timezone.isBlank()
                ? FileSearchSemanticNormalizer.DEFAULT_TIMEZONE : timezone.trim();
        try {
            return ZoneId.of(value);
        } catch (ZoneRulesException exception) {
            throw validationError("timezone 必须是有效的 IANA 时区");
        }
    }

    private LocalDate parseDate(String value, String fieldName) {
        if (value == null) {
            return null;
        }
        if (value.isBlank()) {
            throw validationError(fieldName + " 不能为空");
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException ex) {
            throw validationError(fieldName + " 格式应为 yyyy-MM-dd");
        }
    }

    private BusinessException validationError(String message) {
        return new BusinessException(ApiErrorCode.VALIDATION_ERROR, message);
    }

    /**
     * 检测扩展名是否符合要求。
     */
    private boolean isExtension(String value) {
        return value.matches("[a-z0-9][a-z0-9+_-]{0,23}");
    }
}
