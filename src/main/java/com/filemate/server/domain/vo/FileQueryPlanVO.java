package com.filemate.server.domain.vo;

import com.filemate.server.enums.FileQueryCategory;
import com.filemate.server.enums.FileQueryIntent;
import com.filemate.server.enums.FileQuerySortDirection;
import com.filemate.server.enums.FileQuerySortField;
import com.filemate.server.enums.FileQuerySource;
import lombok.Builder;
import lombok.Value;

import java.util.List;

/**
 * 返回给 Android 并用于本地 Room 查询的受限文件查询计划。
 */
@Value
@Builder
public class FileQueryPlanVO {

    String queryPlanId;
    FileQueryIntent intent;
    List<String> keywords;
    List<FileQueryCategory> categories;
    FileQuerySource source;
    Long modifiedAfterMillis;
    Long modifiedBeforeMillis;
    Long minimumSizeBytes;
    Long maximumSizeBytes;
    boolean favoriteOnly;
    FileQuerySortField sortField;
    FileQuerySortDirection sortDirection;
    int limit;
    double confidence;
}
