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

import java.time.Instant;

/**
 * 在物理文件删除成功后记录清理时间，并清除软删除附件残留的解析正文。
 */
@Service
@RequiredArgsConstructor
public class AttachmentFileCleanupPersistenceService {

    private final FmAttachmentMapper attachmentMapper;
    private final FmAttachmentChunkMapper attachmentChunkMapper;

    @Transactional
    public boolean markFileCleaned(Long attachmentId, Instant cleanedAt) {
        FmAttachment attachment = attachmentMapper.selectById(attachmentId);
        if (attachment == null || attachment.getFileCleanedAt() != null) {
            return false;
        }

        int updated = attachmentMapper.update(
                null,
                new LambdaUpdateWrapper<FmAttachment>()
                        .eq(FmAttachment::getId, attachmentId)
                        .isNull(FmAttachment::getFileCleanedAt)
                        .set(FmAttachment::getFileCleanedAt, cleanedAt)
                        // 软删除记录只保留展示所需元数据，不继续保存解析正文。
                        .set(attachment.getDeletedAt() != null,
                                FmAttachment::getSummaryText, null)
                        .set(attachment.getDeletedAt() != null,
                                FmAttachment::getExtractedCharCount, 0)
                        .set(attachment.getDeletedAt() != null,
                                FmAttachment::getChunkCount, 0)
        );
        if (updated != 1) {
            return false;
        }

        if (attachment.getDeletedAt() != null) {
            attachmentChunkMapper.delete(
                    new LambdaQueryWrapper<FmAttachmentChunk>()
                            .eq(FmAttachmentChunk::getAttachmentId, attachmentId)
            );
        }
        return true;
    }
}
