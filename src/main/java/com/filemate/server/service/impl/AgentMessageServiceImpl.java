package com.filemate.server.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import com.filemate.server.domain.dto.ActivityCandidateDTO;
import com.filemate.server.domain.dto.AgentModelOutputDTO;
import com.filemate.server.domain.dto.CandidateFileDTO;
import com.filemate.server.domain.dto.SendMessageDTO;
import com.filemate.server.domain.po.FmAgentPlan;
import com.filemate.server.domain.po.FmAgentPlanItem;
import com.filemate.server.domain.po.FmApiUsageLog;
import com.filemate.server.domain.po.FmAttachment;
import com.filemate.server.domain.po.FmConversation;
import com.filemate.server.domain.po.FmMessage;
import com.filemate.server.domain.vo.AgentPlanVO;
import com.filemate.server.domain.vo.AgentResponseVO;
import com.filemate.server.domain.vo.MessageVO;
import com.filemate.server.domain.vo.UsageVO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.FileQueryIntent;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.FmAgentPlanItemMapper;
import com.filemate.server.mapper.FmAgentPlanMapper;
import com.filemate.server.mapper.FmApiUsageLogMapper;
import com.filemate.server.mapper.FmAttachmentMapper;
import com.filemate.server.mapper.FmConversationMapper;
import com.filemate.server.mapper.FmMessageMapper;
import com.filemate.server.service.AgentMessageReplayService;
import com.filemate.server.service.ActivityQueryPlanCache;
import com.filemate.server.service.AgentModelOutputParser;
import com.filemate.server.service.AgentPlanOutputValidator;
import com.filemate.server.service.AgentPromptBuilder;
import com.filemate.server.service.AgentStreamListener;
import com.filemate.server.service.DeepSeekClientFactory;
import com.filemate.server.service.FileQueryPlanCache;
import com.filemate.server.service.IAgentMessageService;
import com.filemate.server.service.StreamingJsonAnswerExtractor;
import com.filemate.server.utils.RequestContext;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AgentMessageServiceImpl implements IAgentMessageService {

    private final FmConversationMapper conversationMapper;
    private final FmMessageMapper messageMapper;
    private final FmAttachmentMapper attachmentMapper;
    private final FmAgentPlanMapper planMapper;
    private final FmAgentPlanItemMapper planItemMapper;
    private final FmApiUsageLogMapper usageLogMapper;
    private final DeepSeekClientFactory clientFactory;
    private final ObjectMapper objectMapper;
    private final AgentPromptBuilder promptBuilder;
    private final AgentModelOutputParser modelOutputParser;
    private final AgentPlanOutputValidator planOutputValidator;
    private final FileQueryPlanCache queryPlanCache;
    private final ActivityQueryPlanCache activityQueryPlanCache;
    private final AgentMessageReplayService replayService;
    private final TransactionTemplate transactionTemplate;


    @Override
    public AgentResponseVO send(
            String conversationId, // 会话 ID
            SendMessageDTO request, // 用户请求
            String deepSeekApiKey, // API 密钥
            Long principalId, // 登录用户
            String principalType // 登录用户类型
    ) {
        RequestResolution resolution = resolveRequest(
                conversationId, request, principalId, principalType);//解析用户请求
        if (resolution.replayedResponse() != null) { // 如果请求被重放，则返回重放的响应
            return resolution.replayedResponse();
        }
        PreparedRequest prepared = resolution.preparedRequest(); // 准备请求
        long startedAt = System.nanoTime();// 开始计时
        try {
            // 创建 ChatClient
            ChatClient chatClient = clientFactory.create(
                    principalType, // 登录用户类型
                    deepSeekApiKey, // API 密钥
                    prepared.conversation().getModel() // 模型
            );
            AgentPromptBuilder.AgentPrompt prompt = promptBuilder.build( // 构建提示
                    prepared.conversation(), // 会话
                    prepared.userMessage().getId(),
                    request,
                    prepared.candidates(), // 候选文件
                    prepared.attachments(),
                    prepared.queryPlan(),
                    prepared.activityCandidates(), // 活动查询计划
                    prepared.activityQueryPlan()  // 活动查询计划
            );
            String rawOutput = chatClient.prompt()// 调用 DeepSeek API
                    // 固定账号客户端是单例，模型参数必须在每次请求上覆盖。
                    .options(clientFactory.requestOptions(prepared.conversation().getModel())) // 覆盖模型参数
                    .system(prompt.system())
                    .user(prompt.user()) // 提示
                    .call()
                    .content();
            return completeSuccess(
                    prepared, request, rawOutput, principalId, principalType, startedAt);// 处理成功响应
        } catch (BusinessException ex) {
            handleBusinessFailure(prepared, principalId, principalType, startedAt, ex);
            throw ex;
        } catch (Exception ex) {
            handleProviderFailure(prepared, principalId, principalType, startedAt);
            throw new BusinessException(ApiErrorCode.AI_PROVIDER_ERROR, "AI 服务调用失败");
        }
    }

    @Override
    public void stream(
            String conversationId,
            SendMessageDTO request,
            String deepSeekApiKey,
            Long principalId,
            String principalType,
            AgentStreamListener listener
    ) {
        RequestResolution resolution = resolveRequest(
                conversationId, request, principalId, principalType);
        if (resolution.replayedResponse() != null) {
            replayStream(listener, resolution.replayedResponse());
            return;
        }
        PreparedRequest prepared = resolution.preparedRequest();
        listener.onMessageCreated(
                prepared.userMessage().getPublicId(),
                prepared.assistantMessage().getPublicId()
        );

        long startedAt = System.nanoTime();
        try {
            ChatClient chatClient = clientFactory.create(
                    principalType,
                    deepSeekApiKey,
                    prepared.conversation().getModel()
            );
            AgentPromptBuilder.AgentPrompt prompt = promptBuilder.build(
                    prepared.conversation(),
                    prepared.userMessage().getId(),
                    request,
                    prepared.candidates(),
                    prepared.attachments(),
                    prepared.queryPlan(),
                    prepared.activityCandidates(),
                    prepared.activityQueryPlan()
            );
            StringBuilder rawOutput = new StringBuilder();
            StreamingJsonAnswerExtractor answerExtractor = new StreamingJsonAnswerExtractor();

            // 模型原始分块用于最终严格解析；SSE 只发送解码后的 answer 文本。
            chatClient.prompt()
                    .options(clientFactory.requestOptions(prepared.conversation().getModel()))
                    .system(prompt.system())
                    .user(prompt.user())
                    .stream()
                    .content()
                    .doOnNext(chunk -> {
                        rawOutput.append(chunk);
                        String delta = answerExtractor.accept(chunk);
                        if (!delta.isEmpty()) {
                            listener.onContentDelta(delta);
                        }
                    })
                    .blockLast();

            AgentResponseVO result = completeSuccess(
                    prepared,
                    request,
                    rawOutput.toString(),
                    principalId,
                    principalType,
                    startedAt
            );
            sendFinalAnswerRemainder(listener, answerExtractor, result);
            if (result.getPlan() != null) {
                listener.onPlanCreated(result.getPlan());
            }
            listener.onUsage(result.getUsage());
            listener.onDone();
        } catch (BusinessException ex) {
            handleBusinessFailure(prepared, principalId, principalType, startedAt, ex);
            throw ex;
        } catch (Exception ex) {
            handleProviderFailure(prepared, principalId, principalType, startedAt);
            throw new BusinessException(ApiErrorCode.AI_PROVIDER_ERROR, "AI 服务调用失败");
        }
    }

    /**
     * 聊天（测试）。
     */
    @Override
    public String chat(String question, String conversationId, Long principalId, String principalType) {
        return "";
    }

    /**
     * 创建一个请求准备对象。
     */
    private RequestResolution resolveRequest(
            String conversationId,
            SendMessageDTO request,
            Long principalId,// 登录用户
            String principalType // 登录用户类型
    ) {
        //查会话是否存在、是否属于当前用户、状态是否为 ACTIVE
        FmConversation conversation = findConversation(conversationId, principalId, principalType);
        String requestFingerprint = requestFingerprint(request); // 请求指纹
        //查幂等缓存——同一个 clientMessageId 是否已经处理过
        AgentMessageReplayService.ReplayResult existing = replayService.find(
                conversation.getId(), request.getClientMessageId());
        // 如果存在，则返回重放结果
        if (existing != null) {
            return replayResolution(existing, requestFingerprint, request.getContent());
        }

        // 解析查询计划和活动查询计划
        FileQueryPlanCache.ResolvedQueryPlan queryPlan =
                resolveQueryPlan(request, principalId, principalType);
        ActivityQueryPlanCache.ResolvedActivityQueryPlan activityQueryPlan =
                resolveActivityQueryPlan(request, principalId, principalType);
        // 事务内创建请求，避免并发重复创建
        try {
            PreparedRequest prepared = transactionTemplate.execute(status ->
                    createPreparedRequest(
                            conversation,
                            request,
                            requestFingerprint,
                            queryPlan,
                            activityQueryPlan
                    ));
            // createPreparedRequest 可能返回 null，表示事务回滚了（例如并发创建时唯一键冲突），此时抛出异常让上层重试。
            if (prepared == null) {
                throw new BusinessException(ApiErrorCode.INTERNAL_ERROR);
            }
            return new RequestResolution(prepared, null);
        } catch (DuplicateKeyException duplicate) {
            // 并发重试可能同时通过首次查询，数据库唯一键负责选出唯一请求。
            AgentMessageReplayService.ReplayResult concurrent = replayService.find(
                    conversation.getId(), request.getClientMessageId());
            if (concurrent == null) {
                throw new BusinessException(ApiErrorCode.DUPLICATE_CLIENT_MESSAGE);
            }
            return replayResolution(concurrent, requestFingerprint, request.getContent());
        }
    }

    private PreparedRequest createPreparedRequest(
            FmConversation conversation,
            SendMessageDTO request,
            String requestFingerprint,
            FileQueryPlanCache.ResolvedQueryPlan queryPlan,
            ActivityQueryPlanCache.ResolvedActivityQueryPlan activityQueryPlan
    ) {
        List<CandidateFileDTO> candidates = request.getCandidateFiles() == null
                ? Collections.emptyList() : request.getCandidateFiles();
        if (candidates.size() > 30) {
            throw new BusinessException(
                    ApiErrorCode.FILE_QUERY_PLAN_INVALID,
                    "第二阶段候选文件不能超过 30 个"
            );
        }
        List<ActivityCandidateDTO> activityCandidates =
                request.getActivityCandidates() == null
                        ? Collections.emptyList()
                        : request.getActivityCandidates();
        if (activityCandidates.size() > 30) {
            throw new BusinessException(
                    ApiErrorCode.FILE_QUERY_PLAN_INVALID,
                    "第二阶段活动候选不能超过 30 条"
            );
        }
        if (activityQueryPlan != null && activityCandidates.isEmpty()) {
            throw new BusinessException(
                    ApiErrorCode.FILE_QUERY_PLAN_INVALID,
                    "活动查询计划必须携带 Android 本地筛选结果"
            );
        }
        validateResponseModeForQueryPlan(request, queryPlan);

        //判断title是否为空，如果为空替换成request.getContent()的前20个字符作为title
        if (conversation.getTitle() == null || conversation.getTitle().isEmpty()) {
            String newTitle = request.getContent().trim();
            if (newTitle.length() > 20) {
                newTitle = newTitle.substring(0, 20);
            }
            conversation.setTitle(newTitle);
            conversationMapper.updateById(conversation);
        }
        List<String> attachmentIds = request.getAttachmentIds() == null
                ? Collections.emptyList() : request.getAttachmentIds();
        List<FmAttachment> attachments = resolveAttachments(conversation.getId(), attachmentIds);

        FmMessage userMessage = insertMessage(
                conversation.getId(),
                request.getClientMessageId(),
                requestFingerprint,
                null,
                "USER",
                "TEXT",
                request.getContent().trim(),
                "COMPLETED",
                conversation.getModel()
        );
        linkAttachments(attachments, userMessage.getId());

        FmMessage assistantMessage = insertMessage(
                conversation.getId(),
                null,
                null,
                userMessage.getId(),
                "ASSISTANT",
                "MARKDOWN",
                "",
                "PENDING",
                conversation.getModel()
        );
        recordMessagesCreated(conversation, request.getContent().trim());

        return new PreparedRequest(
                conversation,
                candidates,
                attachments,
                queryPlan,
                activityCandidates,
                activityQueryPlan,
                userMessage,
                assistantMessage
        );
    }

    private FileQueryPlanCache.ResolvedQueryPlan resolveQueryPlan(
            SendMessageDTO request,
            Long principalId,
            String principalType
    ) {
        if (request.getQueryPlanId() == null || request.getQueryPlanId().isBlank()) {
            return null;
        }
        return queryPlanCache.resolve(
                request.getQueryPlanId(),
                principalId,
                principalType
        );
    }

    private ActivityQueryPlanCache.ResolvedActivityQueryPlan resolveActivityQueryPlan(
            SendMessageDTO request,
            Long principalId,
            String principalType
    ) {
        if (request.getActivityQueryPlanId() == null
                || request.getActivityQueryPlanId().isBlank()) {
            return null;
        }
        return activityQueryPlanCache.resolve(
                request.getActivityQueryPlanId(),
                principalId,
                principalType
        );
    }

    /**
     * 验证响应模式是否合法。
     */
    private void validateResponseModeForQueryPlan(
            SendMessageDTO request,
            FileQueryPlanCache.ResolvedQueryPlan queryPlan
    ) {
        if (queryPlan == null) {
            return;
        }
        FileQueryIntent intent = queryPlan.plan().getIntent();
        boolean mutation = intent == FileQueryIntent.RENAME
                || intent == FileQueryIntent.MOVE_TO_TRASH
                || intent == FileQueryIntent.TOGGLE_FAVORITE
                || intent == FileQueryIntent.ADD_TO_VIRTUAL_CATEGORY
                || intent == FileQueryIntent.REMOVE_FROM_VIRTUAL_CATEGORY;
        if (mutation && "ANSWER_ONLY".equals(request.getResponseMode())) {
            throw new BusinessException(
                    ApiErrorCode.FILE_QUERY_PLAN_INVALID,
                    "变更类查询计划必须使用 PLAN_ONLY 或 ANSWER_AND_PLAN"
            );
        }
    }

    /**
     * 重放请求时，验证请求内容是否一致。
     */
    private RequestResolution replayResolution(
            AgentMessageReplayService.ReplayResult replay, // 重放结果
            String requestFingerprint,
            String requestContent
    ) {
        FmMessage original = replay.userMessage();
        boolean sameRequest = original.getRequestFingerprint() != null
                ? original.getRequestFingerprint().equals(requestFingerprint)
                : original.getContent().equals(requestContent.trim());
        if (!sameRequest) {
            throw new BusinessException(
                    ApiErrorCode.DUPLICATE_CLIENT_MESSAGE,
                    "clientMessageId 已被不同的请求内容使用"
            );
        }
        return new RequestResolution(null, replay.response());
    }

    private void replayStream(AgentStreamListener listener, AgentResponseVO response) {
        MessageVO assistant = response.getAssistantMessage();
        listener.onMessageCreated(response.getUserMessageId(), assistant.getId());
        if (assistant.getContent() != null && !assistant.getContent().isEmpty()) {
            listener.onContentDelta(assistant.getContent());
        }
        if (response.getPlan() != null) {
            listener.onPlanCreated(response.getPlan());
        }
        listener.onUsage(response.getUsage());
        listener.onDone();
    }

    /**
     * 指纹覆盖所有影响模型结果的请求字段，但数据库只保存 SHA-256，不保存候选文件明文。
     */
    private String requestFingerprint(SendMessageDTO request) {
        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("content", request.getContent().trim());
        canonical.put("responseMode", request.getResponseMode());
        canonical.put("attachmentIds", request.getAttachmentIds() == null
                ? Collections.emptyList() : request.getAttachmentIds());
        canonical.put("candidateFiles", request.getCandidateFiles() == null
                ? Collections.emptyList() : request.getCandidateFiles());
        canonical.put("activityCandidates", request.getActivityCandidates() == null
                ? Collections.emptyList() : request.getActivityCandidates());
        canonical.put("queryPlanId", request.getQueryPlanId());
        canonical.put("activityQueryPlanId", request.getActivityQueryPlanId());
        canonical.put("assistantTone", request.getAssistantTone());
        canonical.put("customToneInstruction", request.getCustomToneInstruction());
        try {
            byte[] requestBytes = objectMapper.writeValueAsBytes(canonical);
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(requestBytes));
        } catch (JacksonException | NoSuchAlgorithmException exception) {
            throw new BusinessException(
                    ApiErrorCode.VALIDATION_ERROR,
                    "无法生成消息幂等指纹"
            );
        }
    }

    private AgentResponseVO completeSuccess(
            PreparedRequest prepared,
            SendMessageDTO request,
            String rawOutput,
            Long principalId,
            String principalType,
            long startedAt
    ) throws JacksonException {
        AgentModelOutputDTO modelOutput =
                modelOutputParser.parse(rawOutput, request.getResponseMode());
        AgentPlanOutputValidator.ValidatedAgentPlan validatedPlan = planOutputValidator.validate(
                modelOutput.getPlan(),
                prepared.candidates(),
                request.getResponseMode()
        );
        AgentPlanVO plan = createPlanIfNeeded(
                prepared.conversation(),
                prepared.userMessage(),
                prepared.assistantMessage(),
                validatedPlan,
                prepared.candidates()
        );
        String answer = normalizeAnswer(
                modelOutput.getAnswer(), plan, request.getResponseMode());
        int latencyMs = elapsedMillis(startedAt);

        FmMessage assistantMessage = prepared.assistantMessage();
        assistantMessage.setContent(answer);
        assistantMessage.setStatus("COMPLETED");
        assistantMessage.setLatencyMs(latencyMs);
        assistantMessage.setPromptTokens(0);
        assistantMessage.setCompletionTokens(0);
        assistantMessage.setTotalTokens(0);
        messageMapper.updateById(assistantMessage);

        updateConversationAfterReply(prepared.conversation(), answer);
        insertUsageLog(
                prepared.conversation(),
                assistantMessage,
                principalId,
                principalType,
                latencyMs,
                "SUCCESS",
                null
        );

        UsageVO usage = UsageVO.builder()
                .promptTokens(0)
                .completionTokens(0)
                .totalTokens(0)
                .build();
        return AgentResponseVO.builder()
                .userMessageId(prepared.userMessage().getPublicId())
                .assistantMessage(toMessageVO(
                        assistantMessage, Collections.emptyList(), plan))
                .plan(plan)
                .usage(usage)
                .build();
    }

    private void sendFinalAnswerRemainder(
            AgentStreamListener listener,
            StreamingJsonAnswerExtractor extractor,
            AgentResponseVO result
    ) {
        String finalAnswer = result.getAssistantMessage().getContent();
        String streamedAnswer = extractor.getExtractedAnswer();
        if (streamedAnswer.isEmpty()) {
            // ANSWER_ONLY 模式允许模型退化为纯文本，此时结束阶段补发完整答案。
            listener.onContentDelta(finalAnswer);
        } else if (finalAnswer.startsWith(streamedAnswer)
                && finalAnswer.length() > streamedAnswer.length()) {
            listener.onContentDelta(finalAnswer.substring(streamedAnswer.length()));
        }
    }

    private void handleBusinessFailure(
            PreparedRequest prepared,
            Long principalId,
            String principalType,
            long startedAt,
            BusinessException exception
    ) {
        markAssistantFailed(
                prepared.assistantMessage(),
                exception.getErrorCode().name(),
                exception.getMessage()
        );
        insertUsageLog(
                prepared.conversation(),
                prepared.assistantMessage(),
                principalId,
                principalType,
                elapsedMillis(startedAt),
                "FAILED",
                exception.getErrorCode().name()
        );
    }

    private void handleProviderFailure(
            PreparedRequest prepared,
            Long principalId,
            String principalType,
            long startedAt
    ) {
        markAssistantFailed(
                prepared.assistantMessage(),
                ApiErrorCode.AI_PROVIDER_ERROR.name(),
                "AI 服务调用失败"
        );
        insertUsageLog(
                prepared.conversation(),
                prepared.assistantMessage(),
                principalId,
                principalType,
                elapsedMillis(startedAt),
                "FAILED",
                ApiErrorCode.AI_PROVIDER_ERROR.name()
        );
    }

    /**
     * 查找对话
     */
    private FmConversation findConversation(String publicId, Long principalId, String principalType) {
        FmConversation conversation = conversationMapper.selectOne(
                new LambdaQueryWrapper<FmConversation>()
                        .eq(FmConversation::getPublicId, publicId)
                        .isNull(FmConversation::getDeletedAt)
        );
        if (conversation == null || !owns(conversation, principalId, principalType)) {
            throw new BusinessException(ApiErrorCode.CONVERSATION_NOT_FOUND);
        }
        if (!"ACTIVE".equals(conversation.getStatus())) {
            throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, "归档对话不能继续发送消息");
        }
        return conversation;
    }

    private boolean owns(FmConversation conversation, Long principalId, String principalType) {
        return "ACCOUNT".equals(principalType)
                ? conversation.getUserId() != null && conversation.getUserId().equals(principalId)
                : conversation.getGuestId() != null && conversation.getGuestId().equals(principalId);
    }

    private List<FmAttachment> resolveAttachments(Long conversationId, List<String> publicIds) {
        if (publicIds.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> uniqueIds = new HashSet<>(publicIds);
        List<FmAttachment> attachments = attachmentMapper.selectList(
                new LambdaQueryWrapper<FmAttachment>()
                        .eq(FmAttachment::getConversationId, conversationId)
                        .in(FmAttachment::getPublicId, uniqueIds)
                        .isNull(FmAttachment::getDeletedAt)
        );
        if (attachments.size() != uniqueIds.size()) {
            throw new BusinessException(ApiErrorCode.ATTACHMENT_NOT_FOUND);
        }
        for (FmAttachment attachment : attachments) {
            if (!"READY".equals(attachment.getParseStatus())
                    && !"TRUNCATED".equals(attachment.getParseStatus())) {
                throw new BusinessException(ApiErrorCode.ATTACHMENT_NOT_READY);
            }
        }
        return attachments;
    }

    private FmMessage insertMessage(
            Long conversationId,
            String clientMessageId,
            String requestFingerprint,
            Long replyToMessageId,
            String role,
            String contentType,
            String content,
            String status,
            String model
    ) {
        FmMessage message = new FmMessage();
        message.setPublicId(UUID.randomUUID().toString());
        message.setConversationId(conversationId);
        message.setClientMessageId(clientMessageId);
        message.setRequestFingerprint(requestFingerprint);
        message.setReplyToMessageId(replyToMessageId);
        message.setRole(role);
        message.setContentType(contentType);
        message.setContent(content);
        message.setStatus(status);
        message.setModel(model);
        messageMapper.insert(message);
        return message;
    }

    private void linkAttachments(List<FmAttachment> attachments, Long messageId) {
        for (FmAttachment attachment : attachments) {
            attachment.setMessageId(messageId);
            attachmentMapper.updateById(attachment);
        }
    }

    private AgentPlanVO createPlanIfNeeded(
            FmConversation conversation,
            FmMessage sourceMessage,
            FmMessage assistantMessage,
            AgentPlanOutputValidator.ValidatedAgentPlan modelPlan,
            List<CandidateFileDTO> candidates
    ) throws JacksonException {
        if (modelPlan == null) {
            return null;
        }

        Map<Long, CandidateFileDTO> candidateMap = candidates.stream()
                .collect(Collectors.toMap(
                        CandidateFileDTO::getLocalId,
                        item -> item,
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
        List<Long> affectedIds = modelPlan.affectedFileIds();
        boolean confirmation = modelPlan.requiresConfirmation();
        Map<String, Object> parameters = modelPlan.parameters();
        Instant expiresAt = Instant.now().plus(Duration.ofMinutes(15));

        FmAgentPlan plan = new FmAgentPlan();
        plan.setPublicId(UUID.randomUUID().toString());
        plan.setConversationId(conversation.getId());
        plan.setSourceMessageId(sourceMessage.getId());
        plan.setAssistantMessageId(assistantMessage.getId());
        plan.setActionType(modelPlan.action().name());
        plan.setSummary(modelPlan.summary());
        plan.setReason(modelPlan.reason());
        plan.setParametersJson(objectMapper.writeValueAsString(parameters));
        plan.setRequiresConfirmation(confirmation);
        plan.setStatus("PROPOSED");
        plan.setExpiresAt(expiresAt);
        planMapper.insert(plan);

        for (int index = 0; index < affectedIds.size(); index++) {
            Long fileId = affectedIds.get(index);
            FmAgentPlanItem item = new FmAgentPlanItem();
            item.setPlanId(plan.getId());
            item.setItemIndex(index);
            item.setLocalFileId(fileId);
            CandidateFileDTO candidate = candidateMap.get(fileId);
            item.setDisplayNameSnapshot(candidate == null ? null : candidate.getDisplayName());
            item.setExecutionStatus("PENDING");
            planItemMapper.insert(item);
        }

        return AgentPlanVO.builder()
                .planId(plan.getPublicId())
                .action(plan.getActionType())
                .summary(plan.getSummary())
                .reason(plan.getReason())
                .affectedFileIds(affectedIds)
                .parameters(parameters)
                .requiresConfirmation(confirmation)
                .expiresAt(expiresAt.toString())
                .build();
    }

    private String normalizeAnswer(String answer, AgentPlanVO plan, String responseMode) {
        if ("PLAN_ONLY".equals(responseMode)) {
            if (plan == null) {
                throw new BusinessException(ApiErrorCode.AGENT_OUTPUT_INVALID, "Agent 未返回操作计划");
            }
            return answer == null || answer.isBlank() ? "已生成操作计划，请确认。" : answer.trim();
        }
        if (answer == null || answer.isBlank()) {
            return plan == null ? "已处理你的请求。" : "已生成操作计划，请确认。";
        }
        return answer.trim();
    }

    private void updateConversationAfterReply(FmConversation conversation, String answer) {
        conversation.setLastMessageAt(Instant.now());
        conversation.setSummaryText(limit(answer, 1000));
        conversationMapper.updateById(conversation);
    }

    private void recordMessagesCreated(FmConversation conversation, String userContent) {
        conversation.setMessageCount(
                (conversation.getMessageCount() == null ? 0 : conversation.getMessageCount()) + 2
        );
        conversation.setLastMessageAt(Instant.now());
        conversation.setSummaryText(limit(userContent, 1000));
        conversationMapper.updateById(conversation);
    }

    private void markAssistantFailed(FmMessage message, String errorCode, String errorMessage) {
        message.setStatus("FAILED");
        message.setErrorCode(errorCode);
        message.setErrorMessage(limit(errorMessage, 500));
        messageMapper.updateById(message);
    }

    private void insertUsageLog(
            FmConversation conversation,
            FmMessage assistantMessage,
            Long principalId,
            String principalType,
            int latencyMs,
            String status,
            String errorCode
    ) {
        FmApiUsageLog log = new FmApiUsageLog();
        log.setRequestId(RequestContext.getRequestId() == null
                ? UUID.randomUUID().toString() : RequestContext.getRequestId());
        if ("ACCOUNT".equals(principalType)) {
            log.setUserId(principalId);
        } else {
            log.setGuestId(principalId);
        }
        log.setConversationId(conversation.getId());
        log.setMessageId(assistantMessage.getId());
        log.setProvider("DEEPSEEK");
        log.setModel(conversation.getModel());
        log.setOperationType("CHAT");
        log.setKeySource("ACCOUNT".equals(principalType) ? "SERVER" : "USER_PROVIDED");
        log.setStatus(status);
        log.setPromptTokens(0);
        log.setCompletionTokens(0);
        log.setTotalTokens(0);
        log.setLatencyMs(latencyMs);
        log.setErrorCode(errorCode);
        usageLogMapper.insert(log);
    }

    private MessageVO toMessageVO(
            FmMessage message,
            List<FmAttachment> attachments,
            AgentPlanVO plan
    ) {
        List<MessageVO.AttachmentRefVO> refs = attachments.stream()
                .map(attachment -> MessageVO.AttachmentRefVO.builder()
                        .attachmentId(attachment.getPublicId())
                        .fileName(attachment.getOriginalName())
                        .mimeType(attachment.getDetectedMimeType() != null
                                ? attachment.getDetectedMimeType() : attachment.getDeclaredMimeType())
                        .sizeBytes(attachment.getSizeBytes())
                        .parseStatus(attachment.getParseStatus())
                        .build())
                .toList();
        return MessageVO.builder()
                .id(message.getPublicId())
                .role(message.getRole())
                .content(message.getContent())
                .contentType(message.getContentType())
                .status(message.getStatus())
                .attachments(refs)
                .plan(plan)
                .createdAt(message.getCreatedAt() == null ? null : message.getCreatedAt().toString())
                .build();
    }

    private static String limit(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private int elapsedMillis(long startedAt) {
        long millis = (System.nanoTime() - startedAt) / 1_000_000L;
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0, millis));
    }

    /**
     * 非流式和流式调用共享同一份已持久化请求上下文，避免两条链路出现行为漂移。
     */
    private record PreparedRequest(
            FmConversation conversation,
            List<CandidateFileDTO> candidates,
            List<FmAttachment> attachments,
            FileQueryPlanCache.ResolvedQueryPlan queryPlan,
            List<ActivityCandidateDTO> activityCandidates,
            ActivityQueryPlanCache.ResolvedActivityQueryPlan activityQueryPlan,
            FmMessage userMessage,
            FmMessage assistantMessage
    ) {
    }

    private record RequestResolution(
            PreparedRequest preparedRequest,
            AgentResponseVO replayedResponse
    ) {
    }
}
