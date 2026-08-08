package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.Instant;

@Data
@TableName("fm_sync_baseline_batch")
public class FmSyncBaselineBatch {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long sessionId;
    private String batchId;
    private String batchType;
    private String payloadHash;
    private Integer itemCount;
    @TableField(fill = FieldFill.INSERT)
    private Instant createdAt;
}
