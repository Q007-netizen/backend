package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.Instant;

/**
 * 鉴权审计实体。只保存脱敏用户名以及 IP、User-Agent 的哈希。
 */
@Data
@TableName("fm_auth_audit")
public class FmAuthAudit {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String requestId;

    private Long userId;

    private String usernameMasked;

    private String eventType;

    private String failureCode;

    private String ipHash;

    private String userAgentHash;

    private Instant createdAt;
}
