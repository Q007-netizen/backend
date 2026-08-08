package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.Instant;

@Data
@TableName("fm_agent_plan_item")
public class FmAgentPlanItem {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long planId;
    private Integer itemIndex;
    private Long localFileId;
    private Long deviceId;
    private String fileUid;
    private String displayNameSnapshot;
    private String parametersJson;
    private String executionStatus;
    private String errorCode;
    private String errorMessage;
    private Instant executedAt;

    @TableField(fill = FieldFill.INSERT)
    private Instant createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;
}
