package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.Instant;

@Data
@TableName("fm_cloud_virtual_category")
public class FmCloudVirtualCategory {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long deviceId;
    private String generationId;
    private String categoryUid;
    private String name;
    private String colorToken;
    private String iconToken;
    private Integer sortOrder;
    private Long clientVersion;
    private Long serverRevision;
    private Instant deletedAt;
    @TableField(fill = FieldFill.INSERT)
    private Instant createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;
}
