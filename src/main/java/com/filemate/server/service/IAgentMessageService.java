package com.filemate.server.service;

import com.filemate.server.domain.dto.SendMessageDTO;
import com.filemate.server.domain.vo.AgentResponseVO;

public interface IAgentMessageService {

    AgentResponseVO send(
            String conversationId,
            SendMessageDTO request,
            String deepSeekApiKey,
            Long principalId,
            String principalType
    );

    /**
     * 在调用线程中消费模型流，并通过监听器逐段报告事件。
     * Controller 应在专用执行器中调用，避免占用 HTTP 请求线程。
     */
    void stream(
            String conversationId,
            SendMessageDTO request,
            String deepSeekApiKey,
            Long principalId,
            String principalType,
            AgentStreamListener listener
    );

    /**
     * 聊天（测试）。
     */
    String chat(String question,
                String conversationId,
                Long deviceId,// 设备ID
                String principalType,
                String deepSeekApiKey);
}
