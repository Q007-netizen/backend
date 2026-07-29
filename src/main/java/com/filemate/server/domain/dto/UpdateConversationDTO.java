package com.filemate.server.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 修改对话 DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateConversationDTO {

    private String title;
    private String status;
}
