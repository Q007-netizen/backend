package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.Instant;

/**
 * 同步基线会话表
 */
@Data
@TableName("fm_sync_baseline_session")
public class FmSyncBaselineSession {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long deviceId;
    private String generationId;
    private Long expectedFileCount;
    private Long receivedFileCount;
    private Long expectedCategoryCount;
    private Long receivedCategoryCount;
    private Long expectedRelationCount;
    private Long receivedRelationCount;
    private String expectedDigest;
    private String expectedCategoryDigest;
    private String expectedRelationDigest;
    private String status;
    private Instant startedAt;
    private Instant completedAt;
    @TableField(fill = FieldFill.INSERT)
    private Instant createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;
}
