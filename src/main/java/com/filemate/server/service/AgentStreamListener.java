package com.filemate.server.service;

import com.filemate.server.domain.vo.AgentPlanVO;
import com.filemate.server.domain.vo.UsageVO;

/**
 * Agent 流式处理过程中的领域事件监听器。
 *
 * <p>服务层只报告事件内容，不依赖 SSE，以便后续复用到 WebSocket 或其他传输方式。</p>
 */
public interface AgentStreamListener {

    void onMessageCreated(String userMessageId, String assistantMessageId);

    void onContentDelta(String delta);

    void onPlanCreated(AgentPlanVO plan);

    void onUsage(UsageVO usage);

    void onDone();
}
