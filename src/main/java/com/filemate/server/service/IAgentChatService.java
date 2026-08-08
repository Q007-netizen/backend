package com.filemate.server.service;

import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.vo.AgentChatResponseVO;

public interface IAgentChatService {

    AgentChatResponseVO chat(
            AgentChatRequestDTO request,
            String conversationId,
            Long principalId,
            String principalType,
            String deepSeekApiKey
    );
}
