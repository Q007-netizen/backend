package com.filemate.server.domain.vo;

import lombok.Builder;
import lombok.Value;

/**
 * 文件卡片。
 */
@Builder
@Value // 生成只读 Getter，确保文件卡片可以被 Jackson 正确序列化。
public class AgentFileVO {
    String fileUid;
    String deviceId;// 设备uuid
    /**
     * 本地索引记录已不存在时为空，客户端应将该文件显示为已删除。
     */
    Long localFileId;
    String displayName;
    String extension;
    String category;
    Long sizeBytes;
    Long modifiedAtMillis;
    String parentDisplayName;

}
