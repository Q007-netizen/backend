package com.filemate.server.domain.vo;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class AgentResponseVO {
    private String userMessageId;// 用户消息 ID
    private MessageVO assistantMessage;// 助手消息
    private AgentPlanVO plan;// 助手计划
    private UsageVO usage;// 助手使用情况
}
