package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.Instant;

@Data
@TableName("fm_cloud_virtual_category_file")
public class FmCloudVirtualCategoryFile {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long categoryId;
    private Long fileIndexId;
    private String relationUid;
    private Boolean isActive;
    private Long clientVersion;
    private Long serverRevision;
    private Instant assignedAt;
    private Instant removedAt;
    @TableField(fill = FieldFill.INSERT)
    private Instant createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;
}
