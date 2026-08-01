package com.filemate.server.agent;

import com.filemate.server.config.AIProperties;
import com.filemate.server.enums.AgentTypeEnum;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

@Component
public class ChatAgent extends AbstractAgent {

    @Resource
    private AIProperties aiProperties;

    @Override
    public String systemMessage() {
        return aiProperties.getSystemMessage("chat");
    }

    @Override
    public AgentTypeEnum getAgentType() {
        return AgentTypeEnum.CHAT;
    }
}