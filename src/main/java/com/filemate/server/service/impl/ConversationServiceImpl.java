package com.filemate.server.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.filemate.server.domain.dto.CreateConversationDTO;
import com.filemate.server.domain.dto.UpdateConversationDTO;
import com.filemate.server.domain.po.FmAttachment;
import com.filemate.server.domain.po.FmConversation;
import com.filemate.server.domain.po.FmMessage;
import com.filemate.server.domain.vo.ConversationVO;
import com.filemate.server.domain.query.CursorPage;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.FmConversationMapper;
import com.filemate.server.mapper.FmAttachmentMapper;
import com.filemate.server.mapper.FmMessageMapper;
import com.filemate.server.service.IConversationService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.apache.poi.ss.formula.functions.T;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

@Service
public class  ConversationServiceImpl implements IConversationService {

    private static final Logger log = LoggerFactory.getLogger(ConversationServiceImpl.class);
    private static final int MAX_TITLE_LENGTH = 200;

    private final FmConversationMapper conversationMapper;
    private final FmMessageMapper messageMapper;
    private final FmAttachmentMapper attachmentMapper;
    private final int attachmentRetentionDays;

    public ConversationServiceImpl(FmConversationMapper conversationMapper,
                                    FmMessageMapper messageMapper,
                                    FmAttachmentMapper attachmentMapper,
                                    @Value("${filemate.attachment.retention-days:7}")
                                    int attachmentRetentionDays) {
        if (attachmentRetentionDays < 0) {
            throw new IllegalArgumentException(
                    "Attachment retention days must not be negative");
        }
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.attachmentMapper = attachmentMapper;
        this.attachmentRetentionDays = attachmentRetentionDays;
    }

    @Override
    @Transactional



        public ConversationVO create(CreateConversationDTO dto, Long principalId, String principalType) {
        FmConversation conv = new FmConversation();
        conv.setPublicId(UUID.randomUUID().toString());
        // 创建请求允许 title 为 null。数据库字段保持非空，先用空字符串占位，
        // 第一条用户消息到达后由 AgentMessageServiceImpl 自动生成真实标题。
        conv.setTitle(dto.getTitle() != null ? dto.getTitle().trim() : "");
        conv.setModel(dto.getModel() != null ? dto.getModel() : "deepseek-v4-flash");
        conv.setStatus("ACTIVE");// 默认是激活状态
        conv.setMessageCount(0);
        conv.setAttachmentCount(0);
        conv.setAgentIdentity(dto.getAgentIdentity() != null ? dto.getAgentIdentity() : 1);
        conv.setCustomParams(dto.getCustomParams());

        if ("ACCOUNT".equals(principalType)) {
            conv.setUserId(principalId);
        } else {
            conv.setGuestId(principalId);
        }

        conversationMapper.insert(conv);
        return toVO(conv);
    }

    @Override
    public CursorPage<ConversationVO> list(String cursor, int limit,
                                            Long principalId, String principalType) {
        LambdaQueryWrapper<FmConversation> q = new LambdaQueryWrapper<>();
        applyOwnerFilter(q, principalId, principalType);
        q.isNull(FmConversation::getDeletedAt);

        if (cursor != null && !cursor.isEmpty()) {
            long cursorId = decodeCursor(cursor);
            q.lt(FmConversation::getId, cursorId);
        }

        q.orderByDesc(FmConversation::getId);
        q.last("LIMIT " + (limit + 1));

        List<FmConversation> rows = conversationMapper.selectList(q);
        boolean hasMore = rows.size() > limit;
        if (hasMore) {
            rows = rows.subList(0, limit);
        }

        List<ConversationVO> vos = rows.stream().map(this::toVO).toList();
        String nextCursor = hasMore ? encodeCursor(rows.get(rows.size() - 1).getId()) : null;

        return new CursorPage<>(vos, nextCursor, hasMore);
    }


    @Override
    public ConversationVO get(String conversationId, Long principalId, String principalType) {
        FmConversation conv = findByPublicId(conversationId);
        if (conv == null || conv.getDeletedAt() != null) {
            throw new BusinessException(ApiErrorCode.CONVERSATION_NOT_FOUND);
        }
        checkOwnership(conv, principalId, principalType);
        return toVO(conv);
    }

    /**
     * 更新对话的标题和状态。
     * @param conversationId 对话的公共 ID
     * @param dto 更新数据传输对象
     * @param principalId 当前用户或访客的 ID
     * @param principalType 当前主体类型，"ACCOUNT" 或 "GUEST"
     */
    @Override
    @Transactional
    public void update(String conversationId, UpdateConversationDTO dto,
                        Long principalId, String principalType) {
        FmConversation conv = findByPublicId(conversationId);
        if (conv == null || conv.getDeletedAt() != null) {
            throw new BusinessException(ApiErrorCode.CONVERSATION_NOT_FOUND);
        }
        checkOwnership(conv, principalId, principalType);

        if (dto.getTitle() != null) {
            conv.setTitle(dto.getTitle());
        }
        if (dto.getStatus() != null) {
            if (!"ACTIVE".equals(dto.getStatus()) && !"ARCHIVED".equals(dto.getStatus())) {
                throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, "状态只能是 ACTIVE 或 ARCHIVED");
            }
            conv.setStatus(dto.getStatus());
        }
        conversationMapper.updateById(conv);
    }

    @Override
    @Transactional
    public void delete(String conversationId, Long principalId, String principalType) {
        FmConversation conv = findByPublicId(conversationId);
        if (conv == null || conv.getDeletedAt() != null) {
            throw new BusinessException(ApiErrorCode.CONVERSATION_NOT_FOUND);
        }
        checkOwnership(conv, principalId, principalType);

        Instant now = Instant.now();
        conv.setDeletedAt(now);
        conversationMapper.updateById(conv);

        // 级联标记该对话下所有消息为软删除
        LambdaQueryWrapper<FmMessage> msgQ = new LambdaQueryWrapper<>();
        msgQ.eq(FmMessage::getConversationId, conv.getId());
        msgQ.isNull(FmMessage::getDeletedAt);
        List<FmMessage> messages = messageMapper.selectList(msgQ);
        for (FmMessage msg : messages) {
            msg.setDeletedAt(now);
            messageMapper.updateById(msg);
        }

        // 对话立即不可访问，附件原文件在宽限期结束后由每日任务分页清理。
        int attachments = attachmentMapper.update(
                null,
                new LambdaUpdateWrapper<FmAttachment>()
                        .eq(FmAttachment::getConversationId, conv.getId())
                        .isNull(FmAttachment::getDeletedAt)
                        .set(FmAttachment::getDeletedAt, now)
                        .set(FmAttachment::getExpiresAt,
                                now.plus(attachmentRetentionDays, ChronoUnit.DAYS))
                        .set(FmAttachment::getParseStatus, "DELETED")
        );

        log.info("Conversation deleted: publicId={}, messages={}, attachments={}",
                conversationId, messages.size(), attachments);
    }

    @Override
    public void updateConversationTime(String conversationId) {
        conversationMapper.update(
                null,
                new LambdaUpdateWrapper<FmConversation>()
                        .eq(FmConversation::getPublicId, conversationId)
                        .set(FmConversation::getUpdatedAt, Instant.now())
        );
    }

    @Override
    public List<String> list(QueryWrapper<FmConversation> queryWrapper) {
        return conversationMapper.selectList(queryWrapper).stream().map(FmConversation::getPublicId).toList();
    }

    @Override
    public int getAgentIdentity(String conversationId) {
        FmConversation conv = findByPublicId(conversationId);
        if (conv != null) {
            return conv.getAgentIdentity() != null ? conv.getAgentIdentity() : 0;
        }
        return 4;
    }

    @Override
    public void updateTitle(String conversationId, String title, Long principalId, String principalType) {
        //根据conversationId查询对话
        FmConversation conv = conversationMapper.selectOne(
                new LambdaQueryWrapper<FmConversation>()
                        .eq(FmConversation::getPublicId, conversationId)
        );
        if (conv == null || conv.getDeletedAt() != null) {
            throw new BusinessException(ApiErrorCode.CONVERSATION_NOT_FOUND);
        }
        //检查当前主体是否是该对话的拥有者
        checkOwnership(conv, principalId, principalType);
        //如果标题为空，则更新标题
        String normalizedTitle = title == null ? "" : title.trim();
        if ((conv.getTitle() == null || conv.getTitle().trim().isEmpty())
                && !normalizedTitle.isEmpty()) {
            conv.setTitle(truncateByCodePoint(normalizedTitle, MAX_TITLE_LENGTH));
        }
        conversationMapper.updateById(conv);
    }


    // ===== 内部方法 =====

    private FmConversation findByPublicId(String publicId) {
        return conversationMapper.selectOne(
                new LambdaQueryWrapper<FmConversation>()
                        .eq(FmConversation::getPublicId, publicId)
        );
    }

    private void applyOwnerFilter(LambdaQueryWrapper<FmConversation> q,
                                   Long principalId, String principalType) {
        if ("ACCOUNT".equals(principalType)) {
            q.eq(FmConversation::getUserId, principalId);
        } else {
            q.eq(FmConversation::getGuestId, principalId);
        }
    }

    /**
     * 检查当前主体是否是该对话的拥有者。
     */
    private void checkOwnership(FmConversation conv, Long principalId, String principalType) {
        boolean ok = "ACCOUNT".equals(principalType)
                ? conv.getUserId() != null && conv.getUserId().equals(principalId)
                : conv.getGuestId() != null && conv.getGuestId().equals(principalId);
        if (!ok) {
            throw new BusinessException(ApiErrorCode.CONVERSATION_NOT_FOUND);
        }
    }

    private ConversationVO toVO(FmConversation conv) {
        return ConversationVO.builder()
                .id(conv.getPublicId())
                .title(conv.getTitle() == null || conv.getTitle().isBlank() ? "新会话" : conv.getTitle())
                .model(conv.getModel())
                .status(conv.getStatus())
                .messageCount(conv.getMessageCount())
                .attachmentCount(conv.getAttachmentCount())
                .lastMessageAt(conv.getLastMessageAt() != null ? conv.getLastMessageAt().toString() : null)
                .createdAt(conv.getCreatedAt() != null ? conv.getCreatedAt().toString() : null)
                .updatedAt(conv.getUpdatedAt() != null ? conv.getUpdatedAt().toString() : null)
                .build();
    }

    private long decodeCursor(String cursor) {
        return Long.parseLong(new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8));
    }

    private String encodeCursor(long id) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(String.valueOf(id).getBytes(StandardCharsets.UTF_8));
    }

    private String truncateByCodePoint(String value, int maxLength) {
        int codePointCount = value.codePointCount(0, value.length());
        if (codePointCount <= maxLength) {
            return value;
        }
        return value.substring(0, value.offsetByCodePoints(0, maxLength));
    }
}
