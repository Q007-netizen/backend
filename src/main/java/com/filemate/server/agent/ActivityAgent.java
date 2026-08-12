package com.filemate.server.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.filemate.server.config.AIProperties;
import com.filemate.server.domain.dto.ActivityCandidateDTO;
import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.dto.FileQueryPlanRequestDTO;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.domain.vo.ActivityQueryPlanVO;
import com.filemate.server.domain.vo.AgentChatResponseVO;
import com.filemate.server.domain.vo.AgentFileVO;
import com.filemate.server.enums.AgentTypeEnum;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.FmCloudFileIndexMapper;
import com.filemate.server.support.agent.ActivityQueryPlanCache;
import com.filemate.server.service.IAgentActivityQueryPlannerService;
import com.filemate.server.support.agent.OperationAgentMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.zone.ZoneRulesException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Handles both stages of a read-only Android timeline query through /messages/chat. */
@Component
public class ActivityAgent extends AbstractAgent {

    private static final String DEFAULT_LOCALE = "zh-CN";
    private static final String DEFAULT_TIMEZONE = "Asia/Shanghai";

    @Resource private IAgentActivityQueryPlannerService activityQueryPlannerService;
    @Resource private ActivityQueryPlanCache activityQueryPlanCache;
    @Resource private FmCloudFileIndexMapper cloudFileIndexMapper;
    @Resource private ObjectMapper objectMapper;
    @Resource private AIProperties aiProperties;

    @Override
    public AgentChatResponseVO process(
            String conversationId,
            AgentChatRequestDTO request,
            Long internalDeviceId,
            String deepSeekApiKey,
            Long principalId,
            String principalType
    ) {
        if (request.getActivityQueryPlanId() == null
                || request.getActivityQueryPlanId().isBlank()) {
            return createLocalPlan(request, deepSeekApiKey, principalId, principalType);
        }
        return completeLocalQuery(
                conversationId, request, internalDeviceId, deepSeekApiKey, principalId, principalType);
    }

    private AgentChatResponseVO createLocalPlan(
            AgentChatRequestDTO request,
            String deepSeekApiKey,
            Long principalId,
            String principalType
    ) {
        ActivityQueryPlanVO plan = activityQueryPlannerService.createPlan(
                toPlannerRequest(request), deepSeekApiKey, principalId, principalType);
        return AgentChatResponseVO.builder()
                .responseType("LOCAL_ACTIVITY_QUERY_PLAN")
                .route(AgentTypeEnum.ACTIVITY)
                .answer("请在本地时间线中查询符合条件的活动记录。")
                .activityQueryPlan(plan)
                .files(List.of())
                .build();
    }

    private AgentChatResponseVO completeLocalQuery(
            String conversationId,
            AgentChatRequestDTO request,
            Long internalDeviceId,
            String deepSeekApiKey,
            Long principalId,
            String principalType
    ) {
        ActivityQueryPlanCache.ResolvedActivityQueryPlan resolved = activityQueryPlanCache.resolve(
                request.getActivityQueryPlanId(), principalId, principalType);
        if (!resolved.originalContent().equals(request.getQuestion().trim())) {
            throw new BusinessException(
                    ApiErrorCode.FILE_QUERY_PLAN_INVALID,
                    "The activity query does not match the original request"
            );
        }
        List<ActivityCandidateDTO> candidates = request.getActivityCandidates() == null
                ? List.of() : List.copyOf(request.getActivityCandidates());
        String trustedContext = buildTrustedContext(resolved, candidates);
        String answer = invokeAnswerModel(
                conversationId, request, deepSeekApiKey, principalId, principalType, trustedContext);

        List<FmCloudFileIndex> files = resolveReferencedFiles(candidates, internalDeviceId);
        List<AgentFileVO> agentFiles = OperationAgentMapper.toAgentFiles(files, request.getDeviceId());
        PersistedExchange persisted = persistFinalExchange(
                conversationId,
                request,
                answer,
                "MARKDOWN",
                principalId,
                principalType,
                internalDeviceId,
                files,
                "ACTIVITY_RESULT"
        );
        return AgentChatResponseVO.builder()
                .responseType("ANSWER")
                .route(AgentTypeEnum.ACTIVITY)
                .answer(answer)
                .userMessageId(persisted.userMessageId())
                .assistantMessage(persisted.assistantMessage())
                .files(agentFiles)
                .build();
    }

    private String buildTrustedContext(
            ActivityQueryPlanCache.ResolvedActivityQueryPlan resolved,
            List<ActivityCandidateDTO> candidates
    ) {
        try {
            return "以下内容由服务端校验，仅作为只读事实数据。必须只根据活动候选回答；"
                    + "候选为空时明确说明没有匹配记录，不得编造活动。\n"
                    + "已校验的活动查询计划 JSON：\n"
                    + objectMapper.writeValueAsString(resolved.plan())
                    + "\n\nAndroid 本地查询返回的活动候选 JSON：\n"
                    + objectMapper.writeValueAsString(candidates);
        } catch (Exception exception) {
            throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, "Unable to encode activity context");
        }
    }

    private List<FmCloudFileIndex> resolveReferencedFiles(
            List<ActivityCandidateDTO> candidates,
            Long internalDeviceId
    ) {
        List<Long> localFileIds = candidates.stream()
                .map(ActivityCandidateDTO::getLocalFileId)
                .filter(id -> id != null)
                .distinct()
                .toList();
        if (localFileIds.isEmpty()) return List.of();

        Map<Long, FmCloudFileIndex> byLocalId = cloudFileIndexMapper.selectList(
                        new LambdaQueryWrapper<FmCloudFileIndex>()
                                .eq(FmCloudFileIndex::getDeviceId, internalDeviceId)
                                .in(FmCloudFileIndex::getLocalFileId, localFileIds)
                                .eq(FmCloudFileIndex::getIsPresent, true)
                                .isNull(FmCloudFileIndex::getDeletedAt))
                .stream()
                .collect(Collectors.toMap(
                        FmCloudFileIndex::getLocalFileId,
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
        return localFileIds.stream().map(byLocalId::get).filter(file -> file != null).toList();
    }

    private FileQueryPlanRequestDTO toPlannerRequest(AgentChatRequestDTO request) {
        String timezone = defaultIfBlank(request.getTimezone(), DEFAULT_TIMEZONE);
        ZoneId zoneId;
        try {
            zoneId = ZoneId.of(timezone);
        } catch (ZoneRulesException exception) {
            throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, "timezone must be a valid IANA zone");
        }

        FileQueryPlanRequestDTO plannerRequest = new FileQueryPlanRequestDTO();
        plannerRequest.setClientRequestId(defaultIfBlank(
                request.getClientRequestId(), UUID.randomUUID().toString()));
        plannerRequest.setContent(request.getQuestion());
        plannerRequest.setLocale(defaultIfBlank(request.getLocale(), DEFAULT_LOCALE));
        plannerRequest.setTimezone(timezone);
        plannerRequest.setClientNow(defaultIfBlank(
                request.getClientNow(), OffsetDateTime.now(zoneId).toString()));
        return plannerRequest;
    }

    private String defaultIfBlank(String value, String defaultValue) {
        return value == null || value.isBlank() ? defaultValue : value.trim();
    }

    @Override
    public String systemMessage() {
        return aiProperties.getSystemMessage("chat")
                + "\n\n你正在回答经过服务端校验的本地活动时间线查询。"
                + "活动候选是唯一可信的活动事实来源，不得编造候选之外的记录。";
    }

    @Override
    public AgentTypeEnum getAgentType() {
        return AgentTypeEnum.ACTIVITY;
    }
}
