package com.filemate.server.support.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.po.FmAgentPlan;
import com.filemate.server.domain.po.FmAgentPlanItem;
import com.filemate.server.domain.po.FmAttachment;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.domain.po.FmConversation;
import com.filemate.server.domain.po.FmMessage;
import com.filemate.server.domain.po.FmMessageFileRef;
import com.filemate.server.domain.vo.AgentPlanVO;
import com.filemate.server.domain.vo.MessageVO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.FmAgentPlanItemMapper;
import com.filemate.server.mapper.FmAgentPlanMapper;
import com.filemate.server.mapper.FmConversationMapper;
import com.filemate.server.mapper.FmMessageFileRefMapper;
import com.filemate.server.mapper.FmMessageMapper;
import com.filemate.server.service.IConversationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 操作计划持久化服务
 */
@Service
@RequiredArgsConstructor
public class OperationPlanPersistenceService {

    private static final Duration PLAN_TTL = Duration.ofMinutes(15);

    private final IConversationService conversationService;
    private final FmConversationMapper conversationMapper;
    private final FmMessageMapper messageMapper;
    private final FmMessageFileRefMapper messageFileRefMapper;
    private final FmAgentPlanMapper planMapper;
    private final FmAgentPlanItemMapper planItemMapper;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;
    private final AgentChatAttachmentService attachmentService;
    private final AgentChatRequestFingerprint requestFingerprint;

    public PersistedOperationPlan persist(
            String conversationId,
            AgentChatRequestDTO request,
            String assistantContent,
            Long principalId,
            String principalType,
            Long internalDeviceId,
            List<FmCloudFileIndex> files,
            AgentPlanOutputValidator.ValidatedAgentPlan validatedPlan,
            String model
    ) {
        if (request == null || request.getQuestion() == null || request.getQuestion().isBlank()
                || assistantContent == null || assistantContent.isBlank()) {
            throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, "会话消息内容不能为空");
        }
        if (validatedPlan == null) {
            throw new BusinessException(ApiErrorCode.AGENT_OUTPUT_INVALID, "操作计划不能为空");
        }

        conversationService.get(conversationId, principalId, principalType);
        FmConversation conversation = findConversation(conversationId);
        String fingerprint = requestFingerprint.of(request);
        PersistedOperationPlan replay = findReplay(conversation, request.getClientMessageId(), fingerprint);
        if (replay != null) return replay;

        List<FmAttachment> attachments = attachmentService.resolve(
                conversationId, request.getAttachmentIds(), principalId, principalType);
        List<FmCloudFileIndex> targets = files == null ? List.of() : List.copyOf(files);
        Map<Long, FmCloudFileIndex> byLocalId = targets.stream().collect(Collectors.toMap(
                FmCloudFileIndex::getLocalFileId, value -> value, (left, right) -> left,
                LinkedHashMap::new));
        String parametersJson = serialize(validatedPlan.parameters());
        Instant expiresAt = Instant.now().plus(PLAN_TTL);

        return transactionTemplate.execute(status -> {
            FmMessage user = newMessage(conversation.getId(), null, "USER",
                    request.getQuestion().trim(), null);
            user.setClientMessageId(request.getClientMessageId());
            user.setRequestFingerprint(fingerprint);
            messageMapper.insert(user);
            attachmentService.linkToMessage(attachments, user.getId());

            FmMessage assistant = newMessage(conversation.getId(), user.getId(), "ASSISTANT",
                    assistantContent.trim(), model);
            messageMapper.insert(assistant);
            insertFileReferences(assistant.getId(), internalDeviceId, targets);

            FmAgentPlan plan = new FmAgentPlan();
            plan.setPublicId(UUID.randomUUID().toString());
            plan.setConversationId(conversation.getId());
            plan.setSourceMessageId(user.getId());
            plan.setAssistantMessageId(assistant.getId());
            plan.setActionType(validatedPlan.action().name());
            plan.setSummary(validatedPlan.summary());
            plan.setReason(validatedPlan.reason());
            plan.setParametersJson(parametersJson);
            plan.setRequiresConfirmation(true);
            plan.setStatus("PROPOSED");
            plan.setExpiresAt(expiresAt);
            planMapper.insert(plan);

            for (int index = 0; index < validatedPlan.affectedFileIds().size(); index++) {
                Long localId = validatedPlan.affectedFileIds().get(index);
                FmCloudFileIndex file = byLocalId.get(localId);
                if (file == null) {
                    throw new BusinessException(ApiErrorCode.AGENT_OUTPUT_INVALID,
                            "操作计划引用了候选列表之外的文件");
                }
                FmAgentPlanItem item = new FmAgentPlanItem();
                item.setPlanId(plan.getId());
                item.setItemIndex(index);
                item.setLocalFileId(localId);
                item.setDeviceId(internalDeviceId);
                item.setFileUid(file.getFileUid());
                item.setDisplayNameSnapshot(file.getDisplayName());
                item.setExecutionStatus("PENDING");
                planItemMapper.insert(item);
            }

            int count = conversation.getMessageCount() == null ? 0 : conversation.getMessageCount();
            conversation.setMessageCount(count + 2);
            conversation.setLastMessageAt(Instant.now());
            conversation.setSummaryText(limit(assistantContent.trim(), 1_000));
            conversationMapper.updateById(conversation);

            AgentPlanVO planVO = toPlanVO(plan, validatedPlan.affectedFileIds(), validatedPlan.parameters());
            MessageVO messageVO = toMessageVO(assistant, planVO);
            return new PersistedOperationPlan(user.getPublicId(), messageVO, planVO);
        });
    }

    /** Compatibility entry point for agents/tests that have not migrated to request-aware persistence. */
    public AgentPlanVO persist(
            String conversationId,
            String userContent,
            String assistantContent,
            Long principalId,
            String principalType,
            Long internalDeviceId,
            List<FmCloudFileIndex> files,
            AgentPlanOutputValidator.ValidatedAgentPlan validatedPlan,
            String model
    ) {
        AgentChatRequestDTO request = new AgentChatRequestDTO();
        request.setQuestion(userContent);
        return persist(conversationId, request, assistantContent, principalId, principalType,
                internalDeviceId, files, validatedPlan, model).plan();
    }

    private PersistedOperationPlan findReplay(
            FmConversation conversation,
            String clientMessageId,
            String fingerprint
    ) {
        if (clientMessageId == null || clientMessageId.isBlank()) return null;
        FmMessage user = messageMapper.selectOne(new LambdaQueryWrapper<FmMessage>()
                .eq(FmMessage::getConversationId, conversation.getId())
                .eq(FmMessage::getClientMessageId, clientMessageId)
                .isNull(FmMessage::getDeletedAt));
        if (user == null) return null;
        if (!fingerprint.equals(user.getRequestFingerprint())) {
            throw new BusinessException(ApiErrorCode.DUPLICATE_CLIENT_MESSAGE);
        }
        FmMessage assistant = messageMapper.selectOne(new LambdaQueryWrapper<FmMessage>()
                .eq(FmMessage::getReplyToMessageId, user.getId())
                .isNull(FmMessage::getDeletedAt)
                .orderByDesc(FmMessage::getId)
                .last("LIMIT 1"));
        if (assistant == null) return null;
        FmAgentPlan plan = planMapper.selectOne(new LambdaQueryWrapper<FmAgentPlan>()
                .eq(FmAgentPlan::getAssistantMessageId, assistant.getId()));
        if (plan == null) return null;
        List<Long> ids = planItemMapper.selectList(new LambdaQueryWrapper<FmAgentPlanItem>()
                        .eq(FmAgentPlanItem::getPlanId, plan.getId())
                        .orderByAsc(FmAgentPlanItem::getItemIndex))
                .stream().map(FmAgentPlanItem::getLocalFileId).toList();
        Map<String, Object> parameters = deserialize(plan.getParametersJson());
        AgentPlanVO planVO = toPlanVO(plan, ids, parameters);
        return new PersistedOperationPlan(user.getPublicId(), toMessageVO(assistant, planVO), planVO);
    }

    private FmConversation findConversation(String publicId) {
        FmConversation value = conversationMapper.selectOne(new LambdaQueryWrapper<FmConversation>()
                .eq(FmConversation::getPublicId, publicId)
                .isNull(FmConversation::getDeletedAt));
        if (value == null) throw new BusinessException(ApiErrorCode.CONVERSATION_NOT_FOUND);
        return value;
    }

    private FmMessage newMessage(Long conversationId, Long replyTo, String role, String content, String model) {
        FmMessage value = new FmMessage();
        value.setPublicId(UUID.randomUUID().toString());
        value.setConversationId(conversationId);
        value.setReplyToMessageId(replyTo);
        value.setRole(role);
        value.setContentType("TEXT");
        value.setContent(content);
        value.setStatus("COMPLETED");
        value.setModel(model);
        return value;
    }

    private void insertFileReferences(Long messageId, Long deviceId, List<FmCloudFileIndex> files) {
        for (int index = 0; index < files.size(); index++) {
            FmCloudFileIndex file = files.get(index);
            FmMessageFileRef ref = new FmMessageFileRef();
            ref.setMessageId(messageId);
            ref.setDeviceId(deviceId);
            ref.setFileIndexId(file.getId());
            ref.setFileUidSnapshot(file.getFileUid());
            ref.setFileNameSnapshot(file.getDisplayName());
            ref.setReferenceType("OPERATION_TARGET");
            ref.setItemIndex(index);
            messageFileRefMapper.insert(ref);
        }
    }

    private AgentPlanVO toPlanVO(FmAgentPlan plan, List<Long> ids, Map<String, Object> parameters) {
        return AgentPlanVO.builder()
                .planId(plan.getPublicId())
                .action(plan.getActionType())
                .summary(plan.getSummary())
                .reason(plan.getReason())
                .affectedFileIds(ids)
                .parameters(parameters)
                .requiresConfirmation(Boolean.TRUE.equals(plan.getRequiresConfirmation()))
                .expiresAt(plan.getExpiresAt() == null ? null : plan.getExpiresAt().toString())
                .build();
    }

    private MessageVO toMessageVO(FmMessage message, AgentPlanVO plan) {
        return MessageVO.builder()
                .id(message.getPublicId())
                .role(message.getRole())
                .content(message.getContent())
                .contentType(message.getContentType())
                .status(message.getStatus())
                .attachments(List.of())
                .plan(plan)
                .files(List.of())
                .createdAt(message.getCreatedAt() == null ? null : message.getCreatedAt().toString())
                .build();
    }

    private String serialize(Map<String, Object> value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (Exception exception) {
            throw new BusinessException(ApiErrorCode.INTERNAL_ERROR, "无法序列化操作计划");
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> deserialize(String value) {
        if (value == null || value.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(value, Map.class);
        } catch (Exception exception) {
            return Map.of();
        }
    }

    private String limit(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    public record PersistedOperationPlan(
            String userMessageId,
            MessageVO assistantMessage,
            AgentPlanVO plan
    ) {
    }
}
