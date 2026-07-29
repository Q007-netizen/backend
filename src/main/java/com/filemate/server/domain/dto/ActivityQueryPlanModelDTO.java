package com.filemate.server.domain.dto;

import com.filemate.server.enums.ActivityQueryAction;
import com.filemate.server.enums.ActivityQuerySource;
import com.filemate.server.enums.FileQueryCategory;
import com.filemate.server.enums.FileQuerySortDirection;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * DeepSeek 生成的第一阶段时间线查询结果，必须经过服务端校验后才能下发。
 */
@Data
public class ActivityQueryPlanModelDTO {

    private List<String> keywords = new ArrayList<>();
    private List<ActivityQueryAction> actions = new ArrayList<>();
    private List<ActivityQuerySource> sources = new ArrayList<>();
    private List<FileQueryCategory> categories = new ArrayList<>();
    private Long occurredAfterMillis;
    private Long occurredBeforeMillis;
    private FileQuerySortDirection sortDirection;
    private Integer limit;
    private Double confidence;
}
