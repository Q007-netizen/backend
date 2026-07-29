package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.Instant;

/**
 * 固定登录账号实体，对应 fm_user 表。
 */
@Data
@TableName("fm_user")
public class FmUser {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String username;

    private String passwordHash;

    private String displayName;

    private String status;

    private Integer failedLoginCount;

    private Instant lockedUntil;

    private Instant lastLoginAt;

    @TableField(fill = FieldFill.INSERT)
    private Instant createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;
}
