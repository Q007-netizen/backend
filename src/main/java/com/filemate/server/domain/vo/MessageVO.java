package com.filemate.server.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 消息 VO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MessageVO {

    private String id;
    private String role;
    private String content;
    private String contentType;
    private String status;
    private List<AttachmentRefVO> attachments;
    private Object plan;
    private String createdAt;
    private List<AgentFileVO> files;// 关联的文件列表

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AttachmentRefVO {
        private String attachmentId;
        private String fileName;
        private String mimeType;
        private long sizeBytes;
        private String parseStatus;
    }
}
