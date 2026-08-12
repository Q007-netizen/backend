package com.filemate.server.domain.dto;

import com.filemate.server.enums.FileQuerySortDirection;
import com.filemate.server.enums.FileQuerySortField;
import com.filemate.server.enums.FileQueryTimeField;
import lombok.Data;

import java.util.List;

@Data
public class FileSearchParams {
    private String action;          // SEARCH 或 CHAT
    private List<String> keywords;  // 文件名关键词
    private String dateFrom;        // YYYY-MM-DD
    private String dateTo;          // YYYY-MM-DD
    private FileQueryTimeField timeField; // 日期范围按修改时间或索引发现时间过滤
    private String fileType;        // 文件类型（IMAGE → 图片，VIDEO → 视频...）
    private String directory;       // 父目录名 或 sourceType
    private Long sizeMin;           // 最小字节
    private Long sizeMax;           // 最大字节
    private FileQuerySortField sortField;
    private FileQuerySortDirection sortDirection;
    private Integer limit;
}
