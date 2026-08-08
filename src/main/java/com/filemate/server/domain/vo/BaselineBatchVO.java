package com.filemate.server.domain.vo;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class BaselineBatchVO {
    private String batchId;
    private int acceptedCount;
    private long receivedFileCount;
    private long receivedCategoryCount;
    private long receivedRelationCount;
    private boolean duplicate;
}
