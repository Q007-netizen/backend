package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.Instant;

/**
 * 匿名访客身份实体，对应 fm_guest_identity 表。
 */
@Data
@TableName("fm_guest_identity")
public class FmGuestIdentity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String installationHash;

    private String displayName;

    private String status;

    private Instant firstSeenAt;

    private Instant lastSeenAt;

    @TableField(fill = FieldFill.INSERT)
    private Instant createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;
}
