package com.filemate.server.service.impl;

import com.filemate.server.agent.Agent;
import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.vo.AgentChatResponseVO;
import com.filemate.server.enums.AgentTypeEnum;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.support.agent.AgentChatReplayService;
import com.filemate.server.support.agent.AgentRouteResultParser;
import com.filemate.server.service.IAgentChatService;
import com.filemate.server.service.IConversationService;
import com.filemate.server.service.IDeviceResolutionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
public class AgentServiceImpl implements IAgentChatService {
    private static final Set<AgentTypeEnum> SELECTION_AWARE_AGENTS = EnumSet.of(
            AgentTypeEnum.DELETE_FILE,
            AgentTypeEnum.RENAME,
            AgentTypeEnum.MOVE,
            AgentTypeEnum.FAVORITE,
            AgentTypeEnum.CATEGORY
    );

    private final AgentRouteResultParser routeResultParser;
    private final IDeviceResolutionService deviceResolutionService;
    private final IConversationService conversationService;
    private final AgentChatReplayService agentChatReplayService;
    private final List<Agent> agents;
    private final ConcurrentHashMap<String, Object> chatLocks = new ConcurrentHashMap<>();

    @Override
    public AgentChatResponseVO chat(
            AgentChatRequestDTO request,
            String conversationId,
            Long principalId,
            String principalType,
            String deepSeekApiKey
    ) {
        if (request.getClientMessageId() == null || request.getClientMessageId().isBlank()) {
            return chatInternal(request, conversationId, principalId, principalType, deepSeekApiKey);
        }
        String lockKey = conversationId + ":" + request.getClientMessageId();
        Object lock = chatLocks.computeIfAbsent(lockKey, ignored -> new Object());
        try {
            synchronized (lock) {
                return chatInternal(request, conversationId, principalId, principalType, deepSeekApiKey);
            }
        } finally {
            chatLocks.remove(lockKey, lock);
        }
    }

    private AgentChatResponseVO chatInternal(
            AgentChatRequestDTO request,
            String conversationId,
            Long principalId,
            String principalType,
            String deepSeekApiKey
    ) {
        conversationService.get(conversationId, principalId, principalType);

        // Idempotent retries are answered before route or intent model calls.
        AgentChatResponseVO replay = agentChatReplayService.find(conversationId, request);
        if (replay != null) {
            return replay;
        }

        // 获取设备ID
        Long internalDeviceId = deviceResolutionService.resolveOwnedInternalId(
                request.getDeviceId(), principalId, principalType);
        if (internalDeviceId == null) {
            throw new BusinessException(ApiErrorCode.DEVICE_NOT_FOUND);
        }
        if (request.getQuestion() != null && !request.getQuestion().isBlank()) {
            conversationService.updateTitle(
                    conversationId,
                    truncateByCodePoint(request.getQuestion().trim(), 20),
                    principalId,
                    principalType
            );
        }

        boolean activityCompletion = request.getActivityQueryPlanId() != null
                && !request.getActivityQueryPlanId().isBlank();
        boolean hasActivityCandidates = request.getActivityCandidates() != null
                && !request.getActivityCandidates().isEmpty();
        if (!activityCompletion && hasActivityCandidates) {
            throw new BusinessException(
                    ApiErrorCode.VALIDATION_ERROR,
                    "activityCandidates require activityQueryPlanId"
            );
        }
        if (activityCompletion) {
            if (request.getSelectedFileUids() != null && !request.getSelectedFileUids().isEmpty()) {
                throw new BusinessException(
                        ApiErrorCode.VALIDATION_ERROR,
                        "selectedFileUids cannot be used with an activity result"
                );
            }
            Agent activityAgent = findAgentByType(AgentTypeEnum.ACTIVITY);
            if (activityAgent == null) {
                throw new BusinessException(ApiErrorCode.AGENT_NOT_SUPPORTED, "Activity agent is not enabled");
            }
            return activityAgent.process(
                    conversationId, request, internalDeviceId, deepSeekApiKey, principalId, principalType);
        }

        Agent routeAgent = findAgentByType(AgentTypeEnum.ROUTE);
        if (routeAgent == null) {
            throw new BusinessException(ApiErrorCode.AGENT_NOT_SUPPORTED, "路由智能体未启用");
        }
        AgentChatResponseVO routeResponse = routeAgent.process(
                conversationId, request, internalDeviceId, deepSeekApiKey, principalId, principalType);
        AgentTypeEnum agentType = routeResultParser.parse(routeResponse.getAnswer());
        if (agentType == null) {
            throw new BusinessException(
                    ApiErrorCode.AGENT_NOT_SUPPORTED,
                    "当前智能体尚未启用");
        }
        if (request.getSelectedFileUids() != null
                && !request.getSelectedFileUids().isEmpty()
                && !SELECTION_AWARE_AGENTS.contains(agentType)) {
            throw new BusinessException(
                    ApiErrorCode.VALIDATION_ERROR,
                    "selectedFileUids 仅支持文件变更智能体"
            );
        }
        Agent agent = findAgentByType(agentType);
        if (agent == null) {
            throw new BusinessException(
                    ApiErrorCode.AGENT_NOT_SUPPORTED,
                    "当前智能体尚未启用: " + agentType
            );
        }
        return agent.process(
                conversationId, request, internalDeviceId, deepSeekApiKey, principalId, principalType);
    }

    private Agent findAgentByType(AgentTypeEnum agentType) {
        if (agentType == null || agents == null) return null;
        for (Agent agent : agents) {
            if (agent != null && agent.getAgentType() == agentType) return agent;
        }
        return null;
    }

    private String truncateByCodePoint(String value, int maxLength) {
        int count = value.codePointCount(0, value.length());
        if (count <= maxLength) return value;
        return value.substring(0, value.offsetByCodePoints(0, maxLength));
    }
}
