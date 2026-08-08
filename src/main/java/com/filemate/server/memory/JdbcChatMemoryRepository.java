package com.filemate.server.memory;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.filemate.server.domain.po.FmConversation;
import com.filemate.server.domain.po.FmMessage;
import com.filemate.server.mapper.FmConversationMapper;
import com.filemate.server.mapper.FmMessageMapper;
import com.filemate.server.service.IConversationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Slf4j
@RequiredArgsConstructor
public class JdbcChatMemoryRepository implements ChatMemoryRepository {

    private static final int MAX_HISTORY_MESSAGES = 100;

    private final FmMessageMapper messageMapper;
    private final FmConversationMapper conversationMapper;
    private final IConversationService conversationService;

    @Override
    public List<String> findConversationIds() {
        var queryWrapper = new QueryWrapper<FmConversation>();
        queryWrapper.select("DISTINCT public_id");
        return conversationService.list(queryWrapper);
    }

    @Override
    public List<Message> findByConversationId(String conversationPublicId) {
        Long internalId = resolveInternalId(conversationPublicId);
        if (internalId == null) {
            return List.of();
        }

        List<FmMessage> rows = messageMapper.selectList(
                new LambdaQueryWrapper<FmMessage>()
                        .eq(FmMessage::getConversationId, internalId)
                        .isNull(FmMessage::getDeletedAt)
                        .orderByDesc(FmMessage::getId)
                        .last("LIMIT " + MAX_HISTORY_MESSAGES)
        );
        Collections.reverse(rows);

        List<Message> messages = new ArrayList<>();
        for (FmMessage row : rows) {
            if (row.getRole() == null || row.getContent() == null) {
                continue;
            }
            Message message = toSpringAiMessage(row);
            if (message != null) {
                messages.add(message);
            }
        }
        return messages;
    }

    /**
     * MessageWindowChatMemory passes the current window, not only the new turn.
     * Replace the persisted window atomically so replaying an old window cannot
     * create duplicate rows, while identical content from a different turn is
     * still preserved.
     */
    @Override
    @Transactional
    public void saveAll(String conversationPublicId, List<Message> messages) {
        Long internalId = resolveInternalId(conversationPublicId);
        if (internalId == null || messages == null || messages.isEmpty()) {
            return;
        }

        List<FmMessage> entities = new ArrayList<>();
        for (Message message : messages) {
            String role = toRoleString(message);
            String content = message.getText();
            if (role == null || content == null || content.isEmpty()) {
                continue;
            }

            FmMessage entity = new FmMessage();
            entity.setPublicId(UUID.randomUUID().toString());
            entity.setConversationId(internalId);
            entity.setRole(role);
            entity.setContent(content);
            entity.setContentType("TEXT");
            entity.setStatus("COMPLETED");
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            return;
        }

        deleteByConversationId(conversationPublicId);
        for (FmMessage entity : entities) {
            messageMapper.insert(entity);
        }

        FmConversation conversation = conversationMapper.selectById(internalId);
        if (conversation != null) {
            Instant now = Instant.now();
            String latestContent = entities.get(entities.size() - 1).getContent();
            conversation.setMessageCount(entities.size());
            conversation.setLastMessageAt(now);
            conversation.setSummaryText(limit(latestContent, 1000));
            conversation.setUpdatedAt(now);
            conversationMapper.updateById(conversation);
        }
    }

    @Override
    @Transactional
    public void deleteByConversationId(String conversationPublicId) {
        Long internalId = resolveInternalId(conversationPublicId);
        if (internalId == null) {
            return;
        }

        Instant now = Instant.now();
        List<FmMessage> rows = messageMapper.selectList(
                new LambdaQueryWrapper<FmMessage>()
                        .eq(FmMessage::getConversationId, internalId)
                        .isNull(FmMessage::getDeletedAt)
        );
        for (FmMessage row : rows) {
            row.setDeletedAt(now);
            messageMapper.updateById(row);
        }

        FmConversation conversation = conversationMapper.selectById(internalId);
        if (conversation != null) {
            conversation.setMessageCount(0);
            conversation.setLastMessageAt(null);
            conversation.setSummaryText(null);
            conversation.setUpdatedAt(now);
            conversationMapper.updateById(conversation);
        }
    }

    private Long resolveInternalId(String publicId) {
        if (publicId == null || publicId.isBlank()) {
            return null;
        }
        FmConversation conversation = conversationMapper.selectOne(
                new LambdaQueryWrapper<FmConversation>()
                        .eq(FmConversation::getPublicId, publicId)
        );
        return conversation == null ? null : conversation.getId();
    }

    private String toRoleString(Message message) {
        if (message instanceof UserMessage) {
            return "USER";
        }
        if (message instanceof AssistantMessage) {
            return "ASSISTANT";
        }
        return switch (message.getMessageType()) {
            case USER -> "USER";
            case ASSISTANT -> "ASSISTANT";
            case SYSTEM -> "SYSTEM";
            case TOOL -> "TOOL";
        };
    }

    private Message toSpringAiMessage(FmMessage row) {
        String content = row.getContent() == null ? "" : row.getContent();
        return switch (row.getRole().toUpperCase()) {
            case "USER" -> new UserMessage(content);
            case "ASSISTANT" -> new AssistantMessage(content);
            default -> null;
        };
    }

    private String limit(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
