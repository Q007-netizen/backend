package com.filemate.server.support.agent;

import com.filemate.server.domain.po.FmCloudFileIndex;
import lombok.Builder;
import lombok.Value;

/** 单个文件的服务端清理建议结果。 */
@Value
@Builder
public class CleanupSuggestion {

    /** 来自当前主体/设备可信索引的文件，不接受模型提供的文件身份。 */
    FmCloudFileIndex file;
    CleanupReasonCode reasonCode;
    CleanupRiskLevel riskLevel;
    String reason;

    /** HIGH 风险建议不能在首版自动展示或转入删除流程。 */
    public boolean isAutoRecommendable() {
        return riskLevel != null && riskLevel.isAutoRecommendable();
    }
}
