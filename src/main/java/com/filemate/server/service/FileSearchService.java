package com.filemate.server.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.filemate.server.domain.dto.FileSearchParams;
import com.filemate.server.domain.dto.OperationIntentDTO;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.FileQuerySortDirection;
import com.filemate.server.enums.FileQuerySortField;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.FmCloudFileIndexMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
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

    // 文件类型 → fm_cloud_file_index.category 映射
//    private static final Map<String, List<String>> TYPE_TO_CATEGORY = Map.ofEntries(
//            Map.entry("jpg",  List.of("IMAGE")),
//            Map.entry("png",  List.of("IMAGE")),
//            Map.entry("gif",  List.of("IMAGE")),
//            Map.entry("pdf",  List.of("PDF")),
//            Map.entry("doc",  List.of("WORD")),
//            Map.entry("docx", List.of("WORD")),
//            Map.entry("xls",  List.of("EXCEL")),
//            Map.entry("xlsx", List.of("EXCEL")),
//            Map.entry("ppt",  List.of("PPT")),
//            Map.entry("pptx", List.of("PPT")),
//            Map.entry("txt",  List.of("TEXT")),
//            Map.entry("mp4",  List.of("VIDEO")),
//            Map.entry("mkv",  List.of("VIDEO")),
//            Map.entry("mp3",  List.of("AUDIO")),
//            Map.entry("flac", List.of("AUDIO")),
//            Map.entry("zip",  List.of("ARCHIVE")),
//            Map.entry("rar",  List.of("ARCHIVE")),
//            Map.entry("apk",  List.of("APK")),
//            Map.entry("java", List.of("CODE")),
//            Map.entry("py",   List.of("CODE"))
//    );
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
        if (params != null && params.getLimit() != null
                && (params.getLimit() < 1
                || params.getLimit() > FileSearchIntentValidator.MAX_FIND_LIMIT)) {
            throw validationError("FIND limit 必须在 1 到 50 之间");
        }
        int resultLimit = params != null && params.getLimit() != null
                ? params.getLimit() : FileSearchIntentValidator.MAX_FIND_LIMIT;
        return search(params, deviceId, resultLimit);
    }

    public List<FmCloudFileIndex> searchForOperation(
            OperationIntentDTO params,
            Long deviceId
    ) {
        if (params != null && params.getLimit() != null
                && (params.getLimit() < 1
                || params.getLimit() > FileSearchIntentValidator.MAX_OPERATION_LIMIT)) {
            throw validationError("操作型文件查询 limit 必须在 1 到 30 之间");
        }
        int resultLimit = params != null && params.getLimit() != null
                ? params.getLimit() : OperationTargetResolver.MAX_TARGET_COUNT + 1;
        return search(params, deviceId, resultLimit);
    }

    private List<FmCloudFileIndex> search(
            FileSearchParams params,
            Long deviceId,
            int resultLimit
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

        // keywords → display_name LIKE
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
                    w.or().like(FmCloudFileIndex::getDisplayName, kw);
                }
            });
        }

        // dateFrom/dateTo → modified_at_millis
        if (params.getDateFrom() != null) {
            q.ge(FmCloudFileIndex::getModifiedAtMillis, toMillisStart(dateFrom));
        }
        if (params.getDateTo() != null) {
            q.le(FmCloudFileIndex::getModifiedAtMillis, toMillisEnd(dateTo));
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

    private static final ZoneId ZONE_SHANGHAI = ZoneId.of("Asia/Shanghai");

    /** "2026-07-24" → 当天 00:00:00 的 Unix 毫秒（上海时区） */
    private long toMillisStart(LocalDate date) {
        return date.atStartOfDay(ZONE_SHANGHAI).toInstant().toEpochMilli();
    }

    /** "2026-07-30" → 当天 23:59:59.999 的 Unix 毫秒（上海时区） */
    private long toMillisEnd(LocalDate date) {
        return date.plusDays(1).atStartOfDay(ZONE_SHANGHAI).minusNanos(1)
                .toInstant().toEpochMilli();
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
