package com.filemate.server.support.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.po.FmAgentPlan;
import com.filemate.server.domain.po.FmAgentPlanItem;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.domain.po.FmConversation;
import com.filemate.server.domain.po.FmMessage;
import com.filemate.server.domain.po.FmMessageFileRef;
import com.filemate.server.domain.vo.AgentChatResponseVO;
import com.filemate.server.domain.vo.AgentFileVO;
import com.filemate.server.domain.vo.AgentPlanVO;
import com.filemate.server.domain.vo.MessageVO;
import com.filemate.server.enums.AgentTypeEnum;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.FmAgentPlanItemMapper;
import com.filemate.server.mapper.FmAgentPlanMapper;
import com.filemate.server.mapper.FmCloudFileIndexMapper;
import com.filemate.server.mapper.FmConversationMapper;
import com.filemate.server.mapper.FmMessageFileRefMapper;
import com.filemate.server.mapper.FmMessageMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Rebuilds a completed /messages/chat response before any route or intent model call. */
@Service
@RequiredArgsConstructor
public class AgentChatReplayService {
    private final FmConversationMapper conversationMapper;
    private final FmMessageMapper messageMapper;
    private final FmMessageFileRefMapper messageFileRefMapper;
    private final FmCloudFileIndexMapper cloudFileIndexMapper;
    private final FmAgentPlanMapper planMapper;
    private final FmAgentPlanItemMapper planItemMapper;
    private final ObjectMapper objectMapper;
    private final AgentChatRequestFingerprint fingerprint;

    public AgentChatResponseVO find(String conversationPublicId, AgentChatRequestDTO request) {
        if (request.getClientMessageId() == null || request.getClientMessageId().isBlank()) return null;
        FmConversation conversation = conversationMapper.selectOne(
                new LambdaQueryWrapper<FmConversation>()
                        .eq(FmConversation::getPublicId, conversationPublicId)
                        .isNull(FmConversation::getDeletedAt));
        if (conversation == null) return null;

        FmMessage user = messageMapper.selectOne(
                new LambdaQueryWrapper<FmMessage>()
                        .eq(FmMessage::getConversationId, conversation.getId())
                        .eq(FmMessage::getClientMessageId, request.getClientMessageId())
                        .eq(FmMessage::getRole, "USER")
                        .isNull(FmMessage::getDeletedAt));
        if (user == null) return null;
        if (!fingerprint.of(request).equals(user.getRequestFingerprint())) {
            throw new BusinessException(ApiErrorCode.DUPLICATE_CLIENT_MESSAGE);
        }

        FmMessage assistantRow = messageMapper.selectOne(
                new LambdaQueryWrapper<FmMessage>()
                        .eq(FmMessage::getConversationId, conversation.getId())
                        .eq(FmMessage::getReplyToMessageId, user.getId())
                        .eq(FmMessage::getRole, "ASSISTANT")
                        .isNull(FmMessage::getDeletedAt));
        if (assistantRow == null) {
            throw new BusinessException(ApiErrorCode.DUPLICATE_CLIENT_MESSAGE, "The original request is still processing");
        }

        AgentPlanVO plan = findPlan(assistantRow.getId());
        List<AgentFileVO> files = loadFiles(assistantRow.getId(), request.getDeviceId());
        MessageVO assistant = MessageVO.builder()
                .id(assistantRow.getPublicId())
                .role(assistantRow.getRole())
                .content(assistantRow.getContent())
                .contentType(assistantRow.getContentType())
                .status(assistantRow.getStatus())
                .attachments(Collections.emptyList())
                .plan(plan)
                .files(files)
                .createdAt(assistantRow.getCreatedAt() == null ? null : assistantRow.getCreatedAt().toString())
                .build();
        AgentTypeEnum route = inferRoute(
                request, plan, files.isEmpty(), assistantRow.getContent());
        String responseType = plan != null ? "CONFIRMATION_REQUIRED"
                : files.isEmpty() ? "ANSWER" : "FILE_LIST";
        return AgentChatResponseVO.builder()
                .responseType(responseType)
                .route(route)
                .answer(assistant.getContent())
                .userMessageId(user.getPublicId())
                .assistantMessage(assistant)
                .plan(plan)
                .files(files)
                .build();
    }

    private AgentPlanVO findPlan(Long assistantMessageId) {
        FmAgentPlan plan = planMapper.selectOne(
                new LambdaQueryWrapper<FmAgentPlan>()
                        .eq(FmAgentPlan::getAssistantMessageId, assistantMessageId));
        if (plan == null) return null;
        List<Long> fileIds = planItemMapper.selectList(
                        new LambdaQueryWrapper<FmAgentPlanItem>()
                                .eq(FmAgentPlanItem::getPlanId, plan.getId())
                                .orderByAsc(FmAgentPlanItem::getItemIndex))
                .stream().map(FmAgentPlanItem::getLocalFileId).toList();
        return AgentPlanVO.builder()
                .planId(plan.getPublicId())
                .action(plan.getActionType())
                .summary(plan.getSummary())
                .reason(plan.getReason())
                .affectedFileIds(fileIds)
                .parameters(readParameters(plan.getParametersJson()))
                .requiresConfirmation(Boolean.TRUE.equals(plan.getRequiresConfirmation()))
                .expiresAt(plan.getExpiresAt() == null ? null : plan.getExpiresAt().toString())
                .build();
    }

    private Map<String, Object> readParameters(String json) {
        if (json == null || json.isBlank()) return Collections.emptyMap();
        try {
            return objectMapper.readValue(json, new TypeReference<>() { });
        } catch (Exception exception) {
            return Collections.emptyMap();
        }
    }

    private List<AgentFileVO> loadFiles(Long messageId, String publicDeviceId) {
        return messageFileRefMapper.selectList(
                        new LambdaQueryWrapper<FmMessageFileRef>()
                                .eq(FmMessageFileRef::getMessageId, messageId)
                                .orderByAsc(FmMessageFileRef::getItemIndex))
                .stream().map(ref -> toFile(ref, publicDeviceId)).toList();
    }

    private AgentFileVO toFile(FmMessageFileRef ref, String publicDeviceId) {
        FmCloudFileIndex file = ref.getFileIndexId() == null
                ? null : cloudFileIndexMapper.selectById(ref.getFileIndexId());
        return AgentFileVO.builder()
                .fileUid(ref.getFileUidSnapshot()).deviceId(publicDeviceId)
                .localFileId(file == null ? null : file.getLocalFileId())
                .displayName(file == null ? ref.getFileNameSnapshot() : file.getDisplayName())
                .extension(file == null ? null : file.getExtension())
                .category(file == null ? null : file.getCategory())
                .sizeBytes(file == null ? null : file.getSizeBytes())
                .modifiedAtMillis(file == null ? null : file.getModifiedAtMillis())
                .parentDisplayName(file == null ? null : file.getParentDisplayName())
                .build();
    }

    static AgentTypeEnum inferRoute(
            AgentChatRequestDTO request,
            AgentPlanVO plan,
            boolean noFiles,
            String assistantContent
    ) {
        if (request.getActivityQueryPlanId() != null && !request.getActivityQueryPlanId().isBlank()) {
            return AgentTypeEnum.ACTIVITY;
        }
        if (plan != null) {
            return switch (plan.getAction()) {
                case "MOVE_TO_TRASH" -> AgentTypeEnum.DELETE_FILE;
                case "RENAME" -> AgentTypeEnum.RENAME;
                case "MOVE" -> AgentTypeEnum.MOVE;
                case "TOGGLE_FAVORITE" -> AgentTypeEnum.FAVORITE;
                case "CREATE_VIRTUAL_CATEGORY", "ADD_TO_VIRTUAL_CATEGORY", "REMOVE_FROM_VIRTUAL_CATEGORY" -> AgentTypeEnum.CATEGORY;
                default -> AgentTypeEnum.CHAT;
            };
        }
        if (isCleanupResponse(assistantContent)) {
            return AgentTypeEnum.CLEANUP;
        }
        String text = request.getQuestion() == null ? "" : request.getQuestion().toLowerCase(Locale.ROOT);
        if (containsAny(text, "删除", "移入回收站", "delete", "trash")) return AgentTypeEnum.DELETE_FILE;
        if (containsAny(text, "重命名", "改名", "rename")) return AgentTypeEnum.RENAME;
        if (containsAny(text, "移动", "move")) return AgentTypeEnum.MOVE;
        if (containsAny(text, "收藏", "favorite")) return AgentTypeEnum.FAVORITE;
        if (containsAny(text, "分类", "category")) return AgentTypeEnum.CATEGORY;
        return noFiles ? AgentTypeEnum.CHAT : AgentTypeEnum.FIND;
    }

    private static boolean isCleanupResponse(String assistantContent) {
        String content = assistantContent == null ? "" : assistantContent;
        return containsAny(
                content,
                "这些只是清理建议",
                "没有发现明显的临时文件、空文件、重复副本或大型安装包"
        );
    }

    private static boolean containsAny(String value, String... needles) {
        for (String needle : needles) if (value.contains(needle)) return true;
        return false;
    }
}
