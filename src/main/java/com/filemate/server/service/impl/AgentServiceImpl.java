package com.filemate.server.service.impl;

import cn.hutool.core.util.IdUtil;
import cn.hutool.extra.spring.SpringUtil;
import com.filemate.server.agent.Agent;
import com.filemate.server.domain.dto.SendMessageDTO;
import com.filemate.server.domain.vo.AgentResponseVO;
import com.filemate.server.enums.AgentTypeEnum;
import com.filemate.server.service.*;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

//@Service
@RequiredArgsConstructor
public class AgentServiceImpl implements IAgentMessageService{
    @Override
    public AgentResponseVO send(String conversationId, SendMessageDTO request, String deepSeekApiKey, Long principalId, String principalType) {
        return null;
    }

    @Override
    public void stream(String conversationId, SendMessageDTO request, String deepSeekApiKey, Long principalId, String principalType, AgentStreamListener listener) {

    }

    @Override
    public String chat(String question,
                       String conversationId,
                       Long deviceId,
                       String principalType,
                       String deepSeekApiKey) {
        Agent rountAgent = findAgentByType(AgentTypeEnum.ROUTE);
        String response = rountAgent.process(conversationId, question, deepSeekApiKey, deviceId, principalType);
        AgentTypeEnum agentType = AgentTypeEnum.agentNameOf(response);
        Agent agent = findAgentByType(agentType);
        if (agent == null) {
            // 路由返回了未知意图或对应智能体尚未实现，兜底到聊天智能体
            agent = findAgentByType(AgentTypeEnum.CHAT);
        }
        if (agent == null) {
            throw new IllegalStateException("未找到任何可用智能体");
        }
        return agent.process(conversationId, question, deepSeekApiKey, deviceId, principalType);

    }


    private Agent findAgentByType(AgentTypeEnum agentTypeEnum) {
        if (null == agentTypeEnum) {
            return null;
        }

        // 查找Spring容器中所有的Agent实例
        var agents = SpringUtil.getBeansOfType(Agent.class);

        // 遍历所有的Agent实例，找到与给定类型匹配的实例
        for (Agent agent : agents.values()) {
            if (agent.getAgentType() == agentTypeEnum) {
                // 返回匹配的实例
                return agent;
            }
        }

        // 如果未找到匹配的实例，则返回null
        return null;
    }
}
