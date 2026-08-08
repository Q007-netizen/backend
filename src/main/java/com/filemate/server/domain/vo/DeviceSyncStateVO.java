package com.filemate.server.domain.vo;

import lombok.Builder;
import lombok.Data;

import java.time.Instant;

/**
    * 设备同步状态视图对象
    */
@Data
@Builder
public class DeviceSyncStateVO {
    private long expectedCategoryCount;
    private long receivedCategoryCount;
    private long expectedRelationCount;
    private long receivedRelationCount;
    private String deviceId;  // 设备ID
    private String generationId;  // 设备生成ID
    private String baselineStatus;  // 同步状态
    private long expectedFileCount;  // 预期文件数量
    private long receivedFileCount;  // 文件数量
    private long lastClientSequence;  // 文件序号
    private long lastServerRevision; // 版本号
    private Instant lastSyncAt; // 时间戳
}
