package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.Instant;

/**
 * 增量同步幂等日志；自增 id 同时作为全局 serverRevision。
 */
@Data
@TableName("fm_sync_change_log")
public class FmSyncChangeLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long deviceId;
    private String generationId;
    private String clientChangeId;
    private Long clientSequence;
    private String entityType;
    private String entityUid;
    private String operationType;
    private String payloadHash;
    private String resultStatus;
    private String errorCode;
    private Instant receivedAt;
}
