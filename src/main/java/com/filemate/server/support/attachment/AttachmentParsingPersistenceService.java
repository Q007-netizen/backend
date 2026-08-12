package com.filemate.server.support.attachment;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.filemate.server.domain.po.FmAttachment;
import com.filemate.server.domain.po.FmAttachmentChunk;
import com.filemate.server.mapper.FmAttachmentChunkMapper;
import com.filemate.server.mapper.FmAttachmentMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;

/**
 * 管理异步解析状态和正文分段的事务边界。
 *
 * <p>所有终态更新都要求当前状态仍为 PARSING。这样超时或删除先发生时，
 * 迟到的解析结果不会把附件重新改回 READY。</p>
 */
@Service
@RequiredArgsConstructor
public class AttachmentParsingPersistenceService {

    private static final int SUMMARY_CONTEXT_CHARS = 12_000;

    private final FmAttachmentMapper attachmentMapper;
    private final FmAttachmentChunkMapper attachmentChunkMapper;
    private final AttachmentTextChunker textChunker;

    @Transactional
    public boolean markParsing(Long attachmentId) {
        int updated = attachmentMapper.update(
                null,
                new LambdaUpdateWrapper<FmAttachment>()
                        .eq(FmAttachment::getId, attachmentId)
                        .eq(FmAttachment::getParseStatus, "QUEUED")
                        .isNull(FmAttachment::getDeletedAt)
                        .set(FmAttachment::getParseStatus, "PARSING")
                        .set(FmAttachment::getParseErrorCode, null)
                        .set(FmAttachment::getParseErrorMessage, null)
        );
        return updated == 1;
    }

    @Transactional
    public boolean complete(Long attachmentId,
                            AttachmentContentParser.AttachmentParseResult result) {
        List<AttachmentTextChunker.TextChunk> chunks = textChunker.split(result.text());

        // 先用条件更新抢占终态；该行锁会阻止超时和删除与分段写入交叉提交。
        int updated = attachmentMapper.update(
                null,
                new LambdaUpdateWrapper<FmAttachment>()
                        .eq(FmAttachment::getId, attachmentId)
                        .eq(FmAttachment::getParseStatus, "PARSING")
                        .isNull(FmAttachment::getDeletedAt)
                        .set(FmAttachment::getDetectedMimeType, result.detectedMimeType())
                        .set(FmAttachment::getParseStatus, result.status())
                        .set(FmAttachment::getParseErrorCode, result.errorCode())
                        .set(FmAttachment::getParseErrorMessage, result.errorMessage())
                        .set(FmAttachment::getSummaryText,
                                limit(result.text(), SUMMARY_CONTEXT_CHARS))
                        .set(FmAttachment::getExtractedCharCount, result.text().length())
                        .set(FmAttachment::getChunkCount, chunks.size())
                        .set(FmAttachment::getParsedAt, Instant.now())
        );
        if (updated != 1) {
            return false;
        }

        replaceChunks(attachmentId, chunks);
        return true;
    }

    @Transactional
    public void markTimedOut(Long attachmentId) {
        markFailed(
                attachmentId,
                List.of("QUEUED", "PARSING"),
                "PARSE_TIMEOUT",
                "附件解析超时"
        );
    }

    @Transactional
    public void markQueueFull(Long attachmentId) {
        markFailed(
                attachmentId,
                List.of("QUEUED"),
                "PARSE_QUEUE_FULL",
                "附件解析队列繁忙，请稍后重试"
        );
    }

    @Transactional
    public void markUnexpectedFailure(Long attachmentId) {
        markFailed(
                attachmentId,
                List.of("QUEUED", "PARSING"),
                "PARSE_FAILED",
                "文件正文解析失败"
        );
    }

    private void markFailed(Long attachmentId,
                            List<String> allowedStatuses,
                            String errorCode,
                            String errorMessage) {
        attachmentMapper.update(
                null,
                new LambdaUpdateWrapper<FmAttachment>()
                        .eq(FmAttachment::getId, attachmentId)
                        .in(FmAttachment::getParseStatus, allowedStatuses)
                        .isNull(FmAttachment::getDeletedAt)
                        .set(FmAttachment::getParseStatus, "FAILED")
                        .set(FmAttachment::getParseErrorCode, errorCode)
                        .set(FmAttachment::getParseErrorMessage, errorMessage)
                        .set(FmAttachment::getExtractedCharCount, 0)
                        .set(FmAttachment::getChunkCount, 0)
                        .set(FmAttachment::getParsedAt, Instant.now())
        );
    }

    private void replaceChunks(Long attachmentId,
                               List<AttachmentTextChunker.TextChunk> chunks) {
        attachmentChunkMapper.delete(
                new LambdaQueryWrapper<FmAttachmentChunk>()
                        .eq(FmAttachmentChunk::getAttachmentId, attachmentId)
        );

        for (AttachmentTextChunker.TextChunk source : chunks) {
            FmAttachmentChunk chunk = new FmAttachmentChunk();
            chunk.setAttachmentId(attachmentId);
            chunk.setChunkIndex(source.index());
            chunk.setContent(source.content());
            chunk.setCharStart(source.charStart());
            chunk.setCharEnd(source.charEnd());
            chunk.setEstimatedTokens(estimateTokens(source.content()));
            chunk.setContentHash(sha256(
                    source.content().getBytes(StandardCharsets.UTF_8)));
            attachmentChunkMapper.insert(chunk);
        }
    }

    private static String limit(String value, int maxChars) {
        if (value == null || value.length() <= maxChars) {
            return value;
        }
        return value.substring(0, maxChars);
    }

    private static int estimateTokens(String text) {
        int asciiCharacters = 0;
        int nonAsciiCodePoints = 0;
        for (int offset = 0; offset < text.length(); ) {
            int codePoint = text.codePointAt(offset);
            if (codePoint < 128) {
                asciiCharacters++;
            } else {
                nonAsciiCodePoints++;
            }
            offset += Character.charCount(codePoint);
        }
        return Math.max(1, ((asciiCharacters + 3) / 4) + nonAsciiCodePoints);
    }

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(data));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }
}
