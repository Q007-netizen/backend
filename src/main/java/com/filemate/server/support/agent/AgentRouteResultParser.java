package com.filemate.server.support.agent;

import com.filemate.server.enums.AgentTypeEnum;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import org.springframework.stereotype.Component;

/**
 * 严格解析路由智能体的输出。
 *
 * <p>只允许完整的枚举名称；首尾空白可以忽略，但不接受说明文字、
 * Markdown 代码块、引号或大小写变体，避免模型输出被模糊匹配到错误智能体。</p>
 */
@Component
public class AgentRouteResultParser {

    public AgentTypeEnum parse(String rawOutput) {
        if (rawOutput == null || rawOutput.isBlank()) {
            throw invalid("路由智能体未返回意图");
        }

        String normalized = rawOutput.trim();
        final AgentTypeEnum agentType;
        try {
            agentType = AgentTypeEnum.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw invalid("路由智能体必须只返回一个有效枚举值");
        }

        // ROUTE 只能负责分发，不能再次把请求路由给自己。
        if (agentType == AgentTypeEnum.ROUTE) {
            throw invalid("路由智能体不能返回 ROUTE");
        }
        return agentType;
    }

    private BusinessException invalid(String message) {
        return new BusinessException(ApiErrorCode.AGENT_OUTPUT_INVALID, message);
    }
}
