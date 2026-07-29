package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.Instant;

@Data
@TableName("fm_api_usage_log")
public class FmApiUsageLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String requestId;
    private Long userId;
    private Long guestId;
    private Long conversationId;
    private Long messageId;
    private String provider;
    private String model;
    private String operationType;
    private String keySource;
    private String status;
    private Integer promptTokens;
    private Integer completionTokens;
    private Integer totalTokens;
    private Integer latencyMs;
    private String providerRequestId;
    private String errorCode;
    private Instant createdAt;
}
