package com.filemate.server.domain.vo;

import lombok.Builder;
import lombok.Value;

import java.time.Instant;

/**
 * 计划执行认领结果。
 *
 * executionGranted=true 表示当前 clientExecutionId 可以继续执行本地文件操作；
 * startedNow=false 表示这是同一认领 ID 的幂等重试。
 */
@Value
@Builder
public class PlanExecutionStartVO {
    String planId;
    String status;
    boolean executionGranted;
    boolean startedNow;
    Instant startedAt;
}
