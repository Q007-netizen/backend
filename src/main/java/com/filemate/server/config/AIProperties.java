package com.filemate.server.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * AI 智能体配置属性，绑定 application.yml 中 filemate.agent 下的所有配置。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "filemate.agent")
public class AIProperties {

    /** 查询计划 TTL（秒） */
    private int queryPlanTtlSeconds = 300;

    /** 查询规划器超时（秒） */
    private int queryPlannerTimeoutSeconds = 20;

    /** 各智能体系统提示词文件引用，key = 智能体类型名（如 ROUTE、CHAT），value = classpath 资源 */
    private Map<String, Resource> systemMessages = Map.of();

    /**
     * 读取指定智能体的系统提示词文本内容。
     *
     * @param agentType 智能体类型名（如 "ROUTE"）
     * @return 系统提示词文本，找不到则返回空字符串
     */
    public String getSystemMessage(String agentType) {
        Resource resource = systemMessages.get(agentType.toLowerCase());
        if (resource == null || !resource.exists()) {
            return "";
        }
        try {
            return resource.getContentAsString(StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException(
                    "无法读取智能体系统提示词: " + agentType, e);
        }
    }
}
