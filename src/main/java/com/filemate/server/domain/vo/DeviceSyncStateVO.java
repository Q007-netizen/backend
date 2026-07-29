package com.filemate.server.domain.vo;

import lombok.Builder;
import lombok.Data;

import java.time.Instant;

@Data
@Builder
public class DeviceSyncStateVO {
    private String deviceId;
    private String generationId;
    private String baselineStatus;
    private long expectedFileCount;
    private long receivedFileCount;
    private long lastClientSequence;
    private long lastServerRevision;
    private Instant lastSyncAt;
}
