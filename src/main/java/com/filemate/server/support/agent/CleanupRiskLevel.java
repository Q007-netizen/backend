package com.filemate.server.support.agent;

/** 清理建议风险等级。HIGH 风险首版不会自动进入建议列表。 */
public enum CleanupRiskLevel {
    LOW,
    MEDIUM,
    HIGH;

    public boolean isAutoRecommendable() {
        return this != HIGH;
    }
}
