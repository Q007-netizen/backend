package com.filemate.server.support.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.filemate.server.domain.po.FmAttachment;
import com.filemate.server.domain.po.FmConversation;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.FmAttachmentMapper;
import com.filemate.server.mapper.FmConversationMapper;
import com.filemate.server.service.IConversationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Resolves chat attachments without ever treating them as trusted file identities. */
@Service
@RequiredArgsConstructor
public class AgentChatAttachmentService {

    private final IConversationService conversationService;
    private final FmConversationMapper conversationMapper;
    private final FmAttachmentMapper attachmentMapper;

    public List<FmAttachment> resolve(
            String conversationPublicId,
            List<String> attachmentIds,
            Long principalId,
            String principalType
    ) {
        List<String> ids = attachmentIds == null ? List.of() : attachmentIds;
        if (ids.isEmpty()) {
            return Collections.emptyList();
        }
        if (ids.size() > 5 || new HashSet<>(ids).size() != ids.size()) {
            throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, "附件不能重复且最多为 5 个");
        }

        conversationService.get(conversationPublicId, principalId, principalType);
        FmConversation conversation = conversationMapper.selectOne(
                new LambdaQueryWrapper<FmConversation>()
                        .eq(FmConversation::getPublicId, conversationPublicId)
                        .isNull(FmConversation::getDeletedAt)
        );
        if (conversation == null) {
            throw new BusinessException(ApiErrorCode.CONVERSATION_NOT_FOUND);
        }

        List<FmAttachment> rows = attachmentMapper.selectList(
                new LambdaQueryWrapper<FmAttachment>()
                        .eq(FmAttachment::getConversationId, conversation.getId())
                        .in(FmAttachment::getPublicId, ids)
                        .isNull(FmAttachment::getDeletedAt)
        );
        Map<String, FmAttachment> byId = new LinkedHashMap<>();
        rows.forEach(row -> byId.put(row.getPublicId(), row));
        List<FmAttachment> ordered = new ArrayList<>(ids.size());
        for (String id : ids) {
            FmAttachment attachment = byId.get(id);
            if (attachment == null) {
                throw new BusinessException(ApiErrorCode.ATTACHMENT_NOT_FOUND);
            }
            if (!"READY".equals(attachment.getParseStatus())
                    && !"TRUNCATED".equals(attachment.getParseStatus())) {
                throw new BusinessException(ApiErrorCode.ATTACHMENT_NOT_READY);
            }
            if (attachment.getMessageId() != null) {
                throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, "附件已经关联到其他消息");
            }
            ordered.add(attachment);
        }
        return List.copyOf(ordered);
    }

    /** Must be called inside the same transaction that creates the final user message. */
    public void linkToMessage(List<FmAttachment> attachments, Long messageId) {
        for (FmAttachment attachment : attachments == null ? List.<FmAttachment>of() : attachments) {
            FmAttachment current = attachmentMapper.selectById(attachment.getId());
            if (current == null || current.getDeletedAt() != null) {
                throw new BusinessException(ApiErrorCode.ATTACHMENT_NOT_FOUND);
            }
            if (current.getMessageId() != null && !current.getMessageId().equals(messageId)) {
                throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, "附件已经关联到其他消息");
            }
            current.setMessageId(messageId);
            attachmentMapper.updateById(current);
        }
    }
}
