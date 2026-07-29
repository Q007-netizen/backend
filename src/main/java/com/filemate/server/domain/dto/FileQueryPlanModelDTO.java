package com.filemate.server.domain.dto;

import com.filemate.server.enums.FileQueryCategory;
import com.filemate.server.enums.FileQueryIntent;
import com.filemate.server.enums.FileQuerySortDirection;
import com.filemate.server.enums.FileQuerySortField;
import com.filemate.server.enums.FileQuerySource;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * DeepSeek 第一阶段的原始结构化输出。该对象必须经过 Validator 后才能返回给 Android。
 */
@Data
public class FileQueryPlanModelDTO {

    private FileQueryIntent intent;
    private List<String> keywords = new ArrayList<>();
    private List<FileQueryCategory> categories = new ArrayList<>();
    private FileQuerySource source;
    private Long modifiedAfterMillis;
    private Long modifiedBeforeMillis;
    private Long minimumSizeBytes;
    private Long maximumSizeBytes;
    private Boolean favoriteOnly;
    private FileQuerySortField sortField;
    private FileQuerySortDirection sortDirection;
    private Integer limit;
    private Double confidence;
}
