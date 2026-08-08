package com.filemate.server.agent;

import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.vo.AgentChatResponseVO;
import com.filemate.server.enums.AgentTypeEnum;

public interface Agent {
    /**
     * 处理请求
     * @param conversationId
     * @param request
     * @param deepSeekApiKey
     * @param principalId
     * @param principalType
     * @return
     */
    AgentChatResponseVO process(String conversationId,
                                AgentChatRequestDTO request,
                                Long internalDeviceId,
                                String deepSeekApiKey,
                                Long principalId, // 用户ID
                                String principalType);

    /**
     * 获取智能体类型标识
     *
     * @return 代理类型枚举值（如：ROUTE、RECOMMEND等）
     */
    AgentTypeEnum getAgentType();

    /**
     * 获取系统提示信息模板，默认为空字符串，子类可以覆盖重写该方法以返回自定义的系统提示信息。
     *
     * @return 系统提示的文本模板
     */
    default String systemMessage() {
        return "";
    }
}
