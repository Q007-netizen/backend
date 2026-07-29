package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.Instant;

@Data
@TableName("fm_agent_plan")
public class FmAgentPlan {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String publicId;
    private Long conversationId;
    private Long sourceMessageId;
    private Long assistantMessageId;
    private String actionType;
    private String summary;
    private String reason;
    private String parametersJson;
    private Boolean requiresConfirmation;
    private String status;
    private Instant expiresAt;
    private Instant decidedAt;
    private String clientExecutionId;
    private Instant executionStartedAt;
    private Instant executedAt;
    private String resultSummary;

    @TableField(fill = FieldFill.INSERT)
    private Instant createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;
}
