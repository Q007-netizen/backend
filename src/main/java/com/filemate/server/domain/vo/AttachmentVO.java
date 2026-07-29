package com.filemate.server.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 附件 VO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AttachmentVO {

    private String attachmentId;
    private String fileName;
    private String mimeType;
    private long sizeBytes;
    private String sha256;
    private String parseStatus;
    private int extractedChars;
    private int chunkCount;
    private String summaryPreview;
    private String errorCode;
    private String createdAt;
}
