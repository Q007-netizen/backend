package com.filemate.server.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 创建对话请求 DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateConversationDTO {

    private String title;// 对话标题
    private String model;
    private Integer agentIdentity;// 代理身份
    //自定义参数
    private String customParams;
}
