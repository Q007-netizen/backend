package com.filemate.server.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.filemate.server.domain.dto.FileSearchParams;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.mapper.FmCloudFileIndexMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class FileSearchService {

    private final FmCloudFileIndexMapper fileIndexMapper;

    // 文件类型 → fm_cloud_file_index.category 映射
    private static final Map<String, List<String>> TYPE_TO_CATEGORY = Map.ofEntries(
            Map.entry("jpg",  List.of("IMAGE")),
            Map.entry("png",  List.of("IMAGE")),
            Map.entry("gif",  List.of("IMAGE")),
            Map.entry("pdf",  List.of("PDF")),
            Map.entry("doc",  List.of("WORD")),
            Map.entry("docx", List.of("WORD")),
            Map.entry("xls",  List.of("EXCEL")),
            Map.entry("xlsx", List.of("EXCEL")),
            Map.entry("ppt",  List.of("PPT")),
            Map.entry("pptx", List.of("PPT")),
            Map.entry("txt",  List.of("TEXT")),
            Map.entry("mp4",  List.of("VIDEO")),
            Map.entry("mkv",  List.of("VIDEO")),
            Map.entry("mp3",  List.of("AUDIO")),
            Map.entry("flac", List.of("AUDIO")),
            Map.entry("zip",  List.of("ARCHIVE")),
            Map.entry("rar",  List.of("ARCHIVE")),
            Map.entry("apk",  List.of("APK")),
            Map.entry("java", List.of("CODE")),
            Map.entry("py",   List.of("CODE"))
    );

    /**
     * 根据搜索参数在指定设备的文件索引中查询。
     *
     * @param params   大模型提取的搜索参数
     * @param deviceId 客户端当前设备 ID
     * @return 匹配的文件列表，最多 50 条
     */
    public List<FmCloudFileIndex> search(FileSearchParams params, Long deviceId) {
        if (params == null || deviceId == null) {
            return Collections.emptyList();
        }

        LambdaQueryWrapper<FmCloudFileIndex> q = new LambdaQueryWrapper<>();
        q.eq(FmCloudFileIndex::getDeviceId, deviceId)
         .isNull(FmCloudFileIndex::getDeletedAt)
         .eq(FmCloudFileIndex::getIsPresent, true);

        // keywords → display_name LIKE
        if (params.getKeywords() != null && !params.getKeywords().isEmpty()) {
            q.and(w -> {
                for (String kw : params.getKeywords()) {
                    w.or().like(FmCloudFileIndex::getDisplayName, kw);
                }
            });
        }

        // dateFrom/dateTo → modified_at_millis
        if (params.getDateFrom() != null) {
            q.ge(FmCloudFileIndex::getModifiedAtMillis, toMillisStart(params.getDateFrom()));
        }
        if (params.getDateTo() != null) {
            q.le(FmCloudFileIndex::getModifiedAtMillis, toMillisEnd(params.getDateTo()));
        }

        // fileType → category IN (...)
        if (params.getFileType() != null) {
            List<String> categories = TYPE_TO_CATEGORY.getOrDefault(
                    params.getFileType().toLowerCase(),
                    List.of(params.getFileType().toUpperCase()));
            q.in(FmCloudFileIndex::getCategory, categories);
        }

        // directory → parent_display_name 或 source_type
        if (params.getDirectory() != null) {
            q.and(w -> w
                    .like(FmCloudFileIndex::getParentDisplayName, params.getDirectory())
                    .or().like(FmCloudFileIndex::getSourceType, params.getDirectory()));
        }

        // size range
        if (params.getSizeMin() != null) {
            q.ge(FmCloudFileIndex::getSizeBytes, params.getSizeMin());
        }
        if (params.getSizeMax() != null) {
            q.le(FmCloudFileIndex::getSizeBytes, params.getSizeMax());
        }

        q.orderByDesc(FmCloudFileIndex::getModifiedAtMillis);
        q.last("LIMIT 50");
        return fileIndexMapper.selectList(q);
    }

    // ===== 内部方法 =====

    /** "2026-07-24" → 当天 00:00:00 的 Unix 毫秒 */
    private long toMillisStart(String date) {
        return LocalDate.parse(date).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli();
    }

    /** "2026-07-30" → 当天 23:59:59.999 的 Unix 毫秒 */
    private long toMillisEnd(String date) {
        return LocalDate.parse(date).plusDays(1).atStartOfDay().minusNanos(1)
                .toInstant(ZoneOffset.UTC).toEpochMilli();
    }
}
