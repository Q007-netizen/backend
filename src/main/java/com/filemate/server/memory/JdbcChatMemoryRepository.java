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

import java.time.Instant;
import java.util.ArrayList;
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
        queryWrapper.select("DISTINCT publicId");
        return this.conversationService.list(queryWrapper);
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
                        .orderByAsc(FmMessage::getId)
                        .last("LIMIT " + MAX_HISTORY_MESSAGES)
        );

        List<Message> messages = new ArrayList<>();
        for (FmMessage row : rows) {
            if (row.getRole() == null || row.getContent() == null) {
                continue;
            }
            Message msg = toSpringAiMessage(row);
            if (msg != null) {
                messages.add(msg);
            }
        }
        return messages;
    }

    @Override
    public void saveAll(String conversationPublicId, List<Message> messages) {
        Long internalId = resolveInternalId(conversationPublicId);
        if (internalId == null || messages == null || messages.isEmpty()) {
            return;
        }

        for (Message message : messages) {
            String role = toRoleString(message);
            String content = message.getText();
            if (role == null || content == null || content.isEmpty()) {
                continue;
            }

            // 查重：同一会话中相同角色+内容的消息不重复插入
            Long count = messageMapper.selectCount(
                    new LambdaQueryWrapper<FmMessage>()
                            .eq(FmMessage::getConversationId, internalId)
                            .eq(FmMessage::getRole, role)
                            .eq(FmMessage::getContent, content)
                            .isNull(FmMessage::getDeletedAt)
            );
            if (count != null && count > 0) {
                continue;
            }

            FmMessage entity = new FmMessage();
            entity.setPublicId(UUID.randomUUID().toString());
            entity.setConversationId(internalId);
            entity.setRole(role);
            entity.setContent(content);
            entity.setContentType("txt/plain");
            entity.setStatus("COMPLETED");
            messageMapper.insert(entity);
        }
    }

    @Override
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
    }

    // ===== 内部方法 =====

    /**
     * 通过 publicId 反查 FmConversation 的内部自增 ID。
     */
    private Long resolveInternalId(String publicId) {
        if (publicId == null || publicId.isBlank()) {
            return null;
        }
        FmConversation conv = conversationMapper.selectOne(
                new LambdaQueryWrapper<FmConversation>()
                        .eq(FmConversation::getPublicId, publicId)
        );
        return conv != null ? conv.getId() : null;
    }

    /**
     * Spring AI Message → role 字符串。
     */
    private String toRoleString(Message message) {
        if (message instanceof UserMessage) {
            return "user";
        }
        if (message instanceof AssistantMessage) {
            return "assistant";
        }
        return switch (message.getMessageType()) {
            case USER -> "user";
            case ASSISTANT -> "assistant";
            case SYSTEM -> "system";
            case TOOL -> "tool";
        };
    }

    /**
     * FmMessage → Spring AI Message。只转换 user/assistant 两种角色。
     */
    private Message toSpringAiMessage(FmMessage row) {
        String content = row.getContent() != null ? row.getContent() : "";
        return switch (row.getRole()) {
            case "user" -> new UserMessage(content);
            case "assistant" -> new AssistantMessage(content);
            default -> null;
        };
    }
}
