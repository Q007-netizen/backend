package com.filemate.server.domain.model;

import com.filemate.server.domain.vo.AgentChatResponseVO;

/**
 * Agent 聊天请求的幂等占领结果。
 *
 * assistantMessageId 不为空：当前请求首次到达，可以继续执行智能体。
 * replayedResponse 不为空：请求已经完成，直接返回历史结果。
 */
public record AgentChatClaimResult(
        Long userMessageId,
        Long assistantMessageId,
        AgentChatResponseVO replayedResponse
) {

    /**
     * 创建首次请求的占领结果。
     */
    public static AgentChatClaimResult claimed(
            Long userMessageId,
            Long assistantMessageId
    ) {
        return new AgentChatClaimResult(
                userMessageId,
                assistantMessageId,
                null
        );
    }

    /**
     * 创建历史结果回放。
     */
    public static AgentChatClaimResult replay(
            AgentChatResponseVO response
    ) {
        return new AgentChatClaimResult(
                null,
                null,
                response
        );
    }

    /**
     * 判断是否为历史结果回放。
     */
    public boolean isReplay() {
        return replayedResponse != null;
    }
}
