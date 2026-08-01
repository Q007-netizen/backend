package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.Instant;

/**
 * Agent 对话实体，对应 fm_conversation 表。
 */
@Data
@TableName("fm_conversation")
public class FmConversation {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String publicId;

    private Long userId;

    private Long guestId;

    private String title;

    private String model;

    private String status;

    private String summaryText;// 对话摘要

    private Integer messageCount;

    private Integer attachmentCount;

    private Instant lastMessageAt;

    private Instant deletedAt;

    @TableField(fill = FieldFill.INSERT)
    private Instant createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;

    //大模型语气(0-FRIENDLY  1-HUMOROUS  2-PLAYFUL  3-PROFESSIONAL  4-CONCISE  5-CUSTOM)
    private Integer agentIdentity;
    //自定义参数
    private String customParams;
}
