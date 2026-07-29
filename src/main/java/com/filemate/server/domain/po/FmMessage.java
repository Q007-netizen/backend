package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.Instant;

/**
 * 对话消息实体，对应 fm_message 表。
 */
@Data
@TableName("fm_message")
public class FmMessage {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String publicId;

    private Long conversationId;

    private String clientMessageId;

    /**
     * 请求体规范化后的 SHA-256；只保存摘要，不重复保存候选文件等敏感上下文。
     */
    private String requestFingerprint;

    /**
     * Assistant 消息指向触发它的用户消息，供幂等重试准确重建原响应。
     */
    private Long replyToMessageId;

    private String role;

    private String contentType;

    private String content;

    private String status;

    private String model;

    private String providerMessageId;

    private Integer promptTokens;

    private Integer completionTokens;

    private Integer totalTokens;

    private Integer latencyMs;

    private String finishReason;

    private String errorCode;

    private String errorMessage;

    private Instant deletedAt;

    @TableField(fill = FieldFill.INSERT)
    private Instant createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;
}
