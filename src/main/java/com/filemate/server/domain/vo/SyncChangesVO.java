package com.filemate.server.domain.vo;

import lombok.Builder;
import lombok.Data;

import java.time.Instant;
import java.util.List;

@Data
@Builder
public class SyncChangesVO {
    private String deviceId;
    private String generationId;
    private long lastClientSequence;
    private long lastServerRevision;
    private List<ResultItem> results;
    private Instant lastSyncAt;

    @Data
    @Builder
    public static class ResultItem {
        private String clientChangeId;
        private String status;
        private Long serverRevision;
        private String errorCode;
        private String message;
    }
}
