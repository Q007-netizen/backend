package com.filemate.server.domain.vo;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class UsageVO {
    private int promptTokens;
    private int completionTokens;
    private int totalTokens;
}
