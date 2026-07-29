package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.Instant;

@Data
@TableName("fm_cloud_file_activity")
public class FmCloudFileActivity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long deviceId;
    private String generationId;
    private String activityUid;
    private Long fileIndexId;
    private String fileUidSnapshot;
    private String fileNameSnapshot;
    private String actionType;
    private String sourceType;
    private String detail;
    private Long occurredAtMillis;
    private Long clientVersion;
    private Long serverRevision;
    private Instant deletedAt;
    @TableField(fill = FieldFill.INSERT)
    private Instant createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;
}
