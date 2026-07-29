package com.filemate.server.domain.vo;

import com.filemate.server.enums.ActivityQueryAction;
import com.filemate.server.enums.ActivityQuerySource;
import com.filemate.server.enums.FileQueryCategory;
import com.filemate.server.enums.FileQuerySortDirection;
import lombok.Builder;
import lombok.Value;

import java.util.List;

/**
 * 下发给 Android，并由 Android 在本地 Room 时间线中执行的受限查询计划。
 */
@Value
@Builder
public class ActivityQueryPlanVO {

    String activityQueryPlanId;
    List<String> keywords;
    List<ActivityQueryAction> actions;
    List<ActivityQuerySource> sources;
    List<FileQueryCategory> categories;
    Long occurredAfterMillis;
    Long occurredBeforeMillis;
    FileQuerySortDirection sortDirection;
    int limit;
    double confidence;
}
