package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.Instant;

/**
 * 用户主动上传的附件实体，对应 fm_attachment 表。
 */
@Data
@TableName("fm_attachment")
public class FmAttachment {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String publicId;

    private Long conversationId;

    private Long messageId;

    private String clientAttachmentId;

    private String originalName;

    private String storageKey;

    private String declaredMimeType;

    private String detectedMimeType;

    private String extension;

    private Long sizeBytes;

    private String sha256;

    private String parseStatus;

    private String parseErrorCode;

    private String parseErrorMessage;

    private Integer extractedCharCount;

    private Integer chunkCount;

    private String summaryText;

    private Instant parsedAt;

    private Instant expiresAt;

    private Instant deletedAt;

    /**
     * 物理文件已删除的时间；附件元数据记录仍可继续保留。
     */
    private Instant fileCleanedAt;

    @TableField(fill = FieldFill.INSERT)//插入时填充字段
    private Instant createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;
}
