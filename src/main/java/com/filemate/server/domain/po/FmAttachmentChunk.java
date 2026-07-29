package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.Instant;

/**
 * 附件正文分段实体，对应 fm_attachment_chunk 表。
 *
 * <p>charStart/charEnd 使用 Java 字符索引，范围为左闭右开区间，
 * 便于重新定位到清洗后的完整正文。</p>
 */
@Data
@TableName("fm_attachment_chunk")
public class FmAttachmentChunk {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long attachmentId;

    private Integer chunkIndex;

    private String heading;

    private String content;

    private Integer charStart;

    private Integer charEnd;

    private Integer estimatedTokens;

    private String contentHash;

    @TableField(fill = FieldFill.INSERT)
    private Instant createdAt;
}
