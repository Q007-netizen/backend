package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.Instant;

/**
 * Android 客户端设备及其云端同步检查点。
 */
@Data
@TableName("fm_client_device")
public class FmClientDevice {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String publicId;
    private Long userId;
    private Long guestId;
    private String deviceName;
    private String platform;
    private String appVersion;
    private String currentGenerationId;
    private String baselineStatus;
    private Instant baselineCompletedAt;
    private Long lastClientSequence;
    private Long lastServerRevision;
    private Instant lastSyncAt;
    private Instant lastFullReconcileAt;
    private Boolean syncEnabled;
    private Instant revokedAt;
    @TableField(fill = FieldFill.INSERT)
    private Instant createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;
}
