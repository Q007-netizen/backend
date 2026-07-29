package com.filemate.server.service.impl;

import com.filemate.server.domain.po.FmConversation;
import com.filemate.server.domain.po.FmAttachment;
import com.filemate.server.domain.po.FmAttachmentChunk;
import com.filemate.server.domain.vo.AttachmentVO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.infrastructure.AttachmentStorage;
import com.filemate.server.mapper.FmConversationMapper;
import com.filemate.server.mapper.FmAttachmentChunkMapper;
import com.filemate.server.mapper.FmAttachmentMapper;
import com.filemate.server.service.IAttachmentService;
import com.filemate.server.service.event.AttachmentFileCleanupRequestedEvent;
import com.filemate.server.service.event.AttachmentParseRequestedEvent;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AttachmentServiceImpl implements IAttachmentService {

    private static final Logger log = LoggerFactory.getLogger(AttachmentServiceImpl.class);
    private static final int SUMMARY_PREVIEW_CHARS = 1_000;

    private final FmConversationMapper conversationMapper;
    private final FmAttachmentMapper attachmentMapper;
    private final FmAttachmentChunkMapper attachmentChunkMapper;
    private final AttachmentStorage storage;
    private final ApplicationEventPublisher eventPublisher;

    @Value("${filemate.attachment.max-bytes:20971520}")
    private long maxBytes;

    @Override
    @Transactional
    public AttachmentVO upload(String conversationId, String clientAttachmentId,
                                String originalName, String declaredMimeType,
                                byte[] content, Long principalId, String principalType) throws Exception {
        FmConversation conv = findConversationAndCheck(conversationId, principalId, principalType);

        if (content.length > maxBytes) {
            throw new BusinessException(ApiErrorCode.ATTACHMENT_TOO_LARGE);
        }

        FmAttachment existing = attachmentMapper.selectOne(
                new LambdaQueryWrapper<FmAttachment>()
                        .eq(FmAttachment::getConversationId, conv.getId())
                        .eq(FmAttachment::getClientAttachmentId, clientAttachmentId)
                        .isNull(FmAttachment::getDeletedAt)
        );
        if (existing != null) {
            return toVO(existing);
        }

        String sha256 = sha256(content);

        String storageKey = UUID.randomUUID().toString();
        String extension = extractExtension(originalName);
        if (extension != null) {
            storageKey += "." + extension;
        }
        storage.store(new ByteArrayInputStream(content), storageKey);

        FmAttachment att = new FmAttachment();
        att.setPublicId(UUID.randomUUID().toString());
        att.setConversationId(conv.getId());
        att.setClientAttachmentId(clientAttachmentId);
        att.setOriginalName(sanitizeFileName(originalName));
        att.setStorageKey(storageKey);
        att.setDeclaredMimeType(declaredMimeType);
        att.setExtension(extension);
        att.setSizeBytes((long) content.length);
        att.setSha256(sha256);
        att.setParseStatus("QUEUED");
        att.setExtractedCharCount(0);
        att.setChunkCount(0);

        attachmentMapper.insert(att);

        conv.setAttachmentCount(conv.getAttachmentCount() + 1);
        conversationMapper.updateById(conv);
        // 事件监听器在事务提交后才入队，解析线程不会读取到尚未提交的附件记录。
        eventPublisher.publishEvent(new AttachmentParseRequestedEvent(att.getId()));

        log.info("Attachment queued: attachmentId={}, size={}, sha256={}",
                att.getPublicId(), content.length, sha256);

        return toVO(att);
    }

    @Override
    public AttachmentVO get(String attachmentId, Long principalId, String principalType) {
        FmAttachment att = findAttachment(attachmentId);
        FmConversation conv = conversationMapper.selectById(att.getConversationId());
        if (conv == null || conv.getDeletedAt() != null || !isOwner(conv, principalId, principalType)) {
            throw new BusinessException(ApiErrorCode.ATTACHMENT_NOT_FOUND);
        }
        return toVO(att);
    }

    @Override
    @Transactional
    public void delete(String attachmentId, Long principalId, String principalType) {
        FmAttachment att = findAttachment(attachmentId);
        FmConversation conv = conversationMapper.selectById(att.getConversationId());
        if (conv == null || conv.getDeletedAt() != null || !isOwner(conv, principalId, principalType)) {
            throw new BusinessException(ApiErrorCode.ATTACHMENT_NOT_FOUND);
        }

        // 只更新删除相关字段，避免用解析前读取到的旧实体覆盖异步解析结果。
        Instant deletedAt = Instant.now();
        int updated = attachmentMapper.update(
                null,
                new LambdaUpdateWrapper<FmAttachment>()
                        .eq(FmAttachment::getId, att.getId())
                        .isNull(FmAttachment::getDeletedAt)
                        .set(FmAttachment::getDeletedAt, deletedAt)
                        // 主动删除没有宽限期，事务提交后即可清理物理文件。
                        .set(FmAttachment::getExpiresAt, deletedAt)
                        .set(FmAttachment::getParseStatus, "DELETED")
                        .set(FmAttachment::getSummaryText, null)
                        .set(FmAttachment::getExtractedCharCount, 0)
                        .set(FmAttachment::getChunkCount, 0)
        );
        if (updated == 1) {
            // 删除解析正文但保留附件元数据占位，历史消息仍可显示“附件已删除”。
            attachmentChunkMapper.delete(
                    new LambdaQueryWrapper<FmAttachmentChunk>()
                            .eq(FmAttachmentChunk::getAttachmentId, att.getId())
            );
            conv.setAttachmentCount(Math.max(0, conv.getAttachmentCount() - 1));
            conversationMapper.updateById(conv);
            eventPublisher.publishEvent(
                    new AttachmentFileCleanupRequestedEvent(att.getId()));
        }

        log.info("Attachment soft-deleted and cleanup queued: attachmentId={}",
                attachmentId);
    }

    // ===== 内部方法 =====

    private FmConversation findConversationAndCheck(String publicId, Long principalId, String principalType) {
        FmConversation conv = conversationMapper.selectOne(
                new LambdaQueryWrapper<FmConversation>()
                        .eq(FmConversation::getPublicId, publicId)
                        .isNull(FmConversation::getDeletedAt)
        );
        if (conv == null || !isOwner(conv, principalId, principalType)) {
            throw new BusinessException(ApiErrorCode.CONVERSATION_NOT_FOUND);
        }
        return conv;
    }

    private FmAttachment findAttachment(String attachmentId) {
        FmAttachment att = attachmentMapper.selectOne(
                new LambdaQueryWrapper<FmAttachment>()
                        .eq(FmAttachment::getPublicId, attachmentId)
                        .isNull(FmAttachment::getDeletedAt)
        );
        if (att == null) {
            throw new BusinessException(ApiErrorCode.ATTACHMENT_NOT_FOUND);
        }
        return att;
    }

    private boolean isOwner(FmConversation conv, Long principalId, String principalType) {
        return "ACCOUNT".equals(principalType)
                ? conv.getUserId() != null && conv.getUserId().equals(principalId)
                : conv.getGuestId() != null && conv.getGuestId().equals(principalId);
    }

    private AttachmentVO toVO(FmAttachment att) {
        return AttachmentVO.builder()
                .attachmentId(att.getPublicId())
                .fileName(att.getOriginalName())
                .mimeType(att.getDetectedMimeType() != null ? att.getDetectedMimeType() : att.getDeclaredMimeType())
                .sizeBytes(att.getSizeBytes())
                .sha256(att.getSha256())
                .parseStatus(att.getParseStatus())
                .extractedChars(att.getExtractedCharCount())
                .chunkCount(att.getChunkCount())
                .summaryPreview(limit(att.getSummaryText(), SUMMARY_PREVIEW_CHARS))
                .errorCode(att.getParseErrorCode())
                .createdAt(att.getCreatedAt() != null ? att.getCreatedAt().toString() : null)
                .build();
    }

    private static String sha256(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(data);
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static String limit(String value, int maxChars) {
        if (value == null || value.length() <= maxChars) {
            return value;
        }
        return value.substring(0, maxChars);
    }

    private static String extractExtension(String fileName) {
        if (fileName == null) return null;
        int dot = fileName.lastIndexOf('.');
        if (dot < 0) return null;
        return fileName.substring(dot + 1).toLowerCase();
    }

    private static String sanitizeFileName(String fileName) {
        if (fileName == null) return "unknown";
        return fileName.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
    }

}
