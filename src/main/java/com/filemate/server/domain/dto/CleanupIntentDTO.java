package com.filemate.server.domain.dto;

import com.filemate.server.enums.CleanupTimeBasis;
import lombok.Data;

/**
 * CLEANUP 模型可控制的筛选条件。
 *
 * <p>该 DTO 不包含文件身份、路径、URI 或操作确认字段。具体候选文件只能由
 * 服务端基于当前主体和设备的可信索引确定。</p>
 */
@Data
public class CleanupIntentDTO {

    private String action;
    private Long dateFrom;
    private Long dateTo;
    private CleanupTimeBasis timeBasis = CleanupTimeBasis.MODIFIED_AT;
    private String fileType;
    private String directory;
    private Long minimumSizeBytes;
    private Integer limit = 30;

    /** 用户是否明确引用会话中最近一次 SEARCH_RESULT 文件列表。 */
    private Boolean targetFromPreviousList = false;
}
