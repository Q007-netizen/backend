package com.filemate.server.service.impl;

import com.filemate.server.domain.po.*;
import com.filemate.server.domain.vo.AgentFileVO;
import com.filemate.server.domain.vo.AgentPlanVO;
import com.filemate.server.domain.vo.MessageVO;
import com.filemate.server.domain.query.CursorPage;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.*;
import com.filemate.server.service.IDeviceResolutionService;
import com.filemate.server.service.IMessageService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class MessageServiceImpl implements IMessageService {

    private final FmConversationMapper conversationMapper;
    private final FmMessageMapper messageMapper;
    private final FmAttachmentMapper attachmentMapper;
    private final FmAgentPlanMapper planMapper;
    private final FmAgentPlanItemMapper planItemMapper;
    private final ObjectMapper objectMapper;
    private final FmMessageFileRefMapper messageFileRefMapper;
    private final FmCloudFileIndexMapper cloudFileIndexMapper;
    private final IDeviceResolutionService deviceResolutionService;

//    public MessageServiceImpl(FmConversationMapper conversationMapper,
//                              FmMessageMapper messageMapper,
//                              FmAttachmentMapper attachmentMapper,
//                              FmAgentPlanMapper planMapper,
//                              FmAgentPlanItemMapper planItemMapper,
//                              ObjectMapper objectMapper) {
//        this.conversationMapper = conversationMapper;
//        this.messageMapper = messageMapper;
//        this.attachmentMapper = attachmentMapper;
//        this.planMapper = planMapper;
//        this.planItemMapper = planItemMapper;
//        this.objectMapper = objectMapper;
//    }

    /**
     * 获取对话消息列表，支持分页和游标。
     * @param conversationId
     * @param cursor
     * @param limit
     * @param principalId
     * @param principalType
     * @return
     */
    @Override
    public CursorPage<MessageVO> list(String conversationId, String cursor, int limit,
                                       Long principalId, String principalType) {
        // 校验对话归属
        FmConversation conv = conversationMapper.selectOne(
                new LambdaQueryWrapper<FmConversation>()
                        .eq(FmConversation::getPublicId, conversationId)
                        .isNull(FmConversation::getDeletedAt)
        );
        if (conv == null) {
            throw new BusinessException(ApiErrorCode.CONVERSATION_NOT_FOUND);
        }
        boolean ok = "ACCOUNT".equals(principalType)
                ? conv.getUserId() != null && conv.getUserId().equals(principalId)
                : conv.getGuestId() != null && conv.getGuestId().equals(principalId);
        if (!ok) {
            throw new BusinessException(ApiErrorCode.CONVERSATION_NOT_FOUND);
        }

        LambdaQueryWrapper<FmMessage> q = new LambdaQueryWrapper<>();
        q.eq(FmMessage::getConversationId, conv.getId());
        q.isNull(FmMessage::getDeletedAt);

        if (cursor != null && !cursor.isEmpty()) {
            long cursorId = decodeCursor(cursor);
            q.lt(FmMessage::getId, cursorId);
        }

        q.orderByDesc(FmMessage::getId);
        q.last("LIMIT " + (limit + 1));

        List<FmMessage> rows = messageMapper.selectList(q);
        boolean hasMore = rows.size() > limit;
        if (hasMore) {
            rows = rows.subList(0, limit);
        }

        List<MessageVO> vos = rows.stream().map(this::messageToVO).toList();
        String nextCursor = hasMore ? encodeCursor(rows.get(rows.size() - 1).getId()) : null;

        return new CursorPage<>(vos, nextCursor, hasMore);
    }

    // ===== 内部方法 =====

    // 将数据库消息对象转换为前端VO对象
    private MessageVO messageToVO(FmMessage msg) {
        List<FmAttachment> attachments = attachmentMapper.selectList(
                new LambdaQueryWrapper<FmAttachment>()
                        .eq(FmAttachment::getMessageId, msg.getId())
                        .isNull(FmAttachment::getDeletedAt)
                        .orderByAsc(FmAttachment::getId)
        );
        List<MessageVO.AttachmentRefVO> attachmentRefs = attachments.stream()
                .map(attachment -> MessageVO.AttachmentRefVO.builder()
                        .attachmentId(attachment.getPublicId())
                        .fileName(attachment.getOriginalName())
                        .mimeType(attachment.getDetectedMimeType() != null
                                ? attachment.getDetectedMimeType() : attachment.getDeclaredMimeType())
                        .sizeBytes(attachment.getSizeBytes())
                        .parseStatus(attachment.getParseStatus())
                        .build())
                .toList();
        AgentPlanVO plan = findPlan(msg.getId());
        List<FmMessageFileRef> refs = messageFileRefMapper.selectList(
                new LambdaQueryWrapper<FmMessageFileRef>()
                        .eq(FmMessageFileRef::getMessageId, msg.getId())
                        .orderByAsc(FmMessageFileRef::getItemIndex)
        );
        List<AgentFileVO> files = refs.stream()
                .map(ref -> {
                    FmCloudFileIndex file = resolveFile(ref);
                    boolean fileAvailable = isAvailable(file);
                    return AgentFileVO.builder()
                            .fileUid(ref.getFileUidSnapshot())
                            .deviceId(deviceResolutionService.resolvePublicId(ref.getDeviceId()))
                            .localFileId(fileAvailable ? file.getLocalFileId() : null)
                            .displayName(fileAvailable
                                    ? file.getDisplayName()
                                    : ref.getFileNameSnapshot())
                            .extension(fileAvailable ? file.getExtension() : null)
                            .category(fileAvailable ? file.getCategory() : null)
                            .sizeBytes(fileAvailable ? file.getSizeBytes() : null)
                            .modifiedAtMillis(fileAvailable ? file.getModifiedAtMillis() : null)
                            .parentDisplayName(fileAvailable ? file.getParentDisplayName() : null)
                            .build();
                })
                .toList();
        return MessageVO.builder()
                .id(msg.getPublicId())
                .role(msg.getRole())
                .content(msg.getContent())
                .contentType(msg.getContentType())
                .status(msg.getStatus())
                .attachments(attachmentRefs)
                .plan(plan)
                .files(files)
                .createdAt(msg.getCreatedAt() != null ? msg.getCreatedAt().toString() : null)
                .build();
    }

    private AgentPlanVO findPlan(Long assistantMessageId) {
        FmAgentPlan plan = planMapper.selectOne(
                new LambdaQueryWrapper<FmAgentPlan>()
                        .eq(FmAgentPlan::getAssistantMessageId, assistantMessageId)
        );
        if (plan == null) {
            return null;
        }
        List<Long> fileIds = planItemMapper.selectList(
                new LambdaQueryWrapper<FmAgentPlanItem>()
                        .eq(FmAgentPlanItem::getPlanId, plan.getId())
                        .orderByAsc(FmAgentPlanItem::getItemIndex)
        ).stream().map(FmAgentPlanItem::getLocalFileId).toList();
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
        if (json == null || json.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return Collections.emptyMap();
        }
    }

    private long decodeCursor(String cursor) {
        return Long.parseLong(new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8));
    }

    private String encodeCursor(long id) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(String.valueOf(id).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 判断文件索引可用性
     */
    private FmCloudFileIndex resolveFile(FmMessageFileRef ref) {
        FmCloudFileIndex file = null;

        // 第一次：根据历史保存的索引 ID 查询
        if (ref.getFileIndexId() != null) {
            file = cloudFileIndexMapper.selectById(ref.getFileIndexId());
        }

        // 旧索引不存在、已删除或不可用时，按稳定身份重新查询
        if (!isAvailable(file)
                && ref.getDeviceId() != null
                && ref.getFileUidSnapshot() != null) {

            file = cloudFileIndexMapper.selectOne(
                    new LambdaQueryWrapper<FmCloudFileIndex>()
                            .eq(FmCloudFileIndex::getDeviceId, ref.getDeviceId())
                            .eq(FmCloudFileIndex::getFileUid, ref.getFileUidSnapshot())
                            .eq(FmCloudFileIndex::getIsPresent, true)
                            .isNull(FmCloudFileIndex::getDeletedAt)
                            .orderByDesc(FmCloudFileIndex::getId)
                            .last("LIMIT 1")
            );
        }

        return isAvailable(file) ? file : null;
    }

    /**
     * 判断文件索引是否可用
     */
    private boolean isAvailable(FmCloudFileIndex file) {
        return file != null
                && file.getDeletedAt() == null
                && Boolean.TRUE.equals(file.getIsPresent());
    }
}
