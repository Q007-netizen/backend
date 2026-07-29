package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.Instant;

/**
 * Refresh Token 实体，对应 fm_refresh_token 表。
 * 只保存 Token 的 SHA-256 哈希，不保存明文。
 */
@Data
@TableName("fm_refresh_token")
public class FmRefreshToken {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long guestId;

    private String tokenHash;

    private String tokenFamilyId;

    private String deviceName;

    private String clientVersion;

    private Instant expiresAt;

    private Instant lastUsedAt;

    private Instant revokedAt;

    private String revokeReason; //撤销原因

    private String replacedByTokenHash;//旧 Refresh Token

    @TableField(fill = FieldFill.INSERT)//插入时填充字段
    private Instant createdAt;//创建时间
}
