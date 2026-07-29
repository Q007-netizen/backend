package com.filemate.server.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 对话列表项 VO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConversationVO {

    private String id;
    private String title;
    private String model;
    private String status;
    private String lastMessagePreview;
    private String lastMessageAt;
    private int messageCount;
    private int attachmentCount;
    private String createdAt;
    private String updatedAt;
}
