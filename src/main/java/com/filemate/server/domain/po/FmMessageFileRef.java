package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.Instant;

@Data
@TableName("fm_message_file_ref")
public class FmMessageFileRef {
    @TableId(type = IdType.AUTO)// 主键类型为自增
    private Long id;
    private Long messageId;
    private Long deviceId;
    private Long fileIndexId;
    private String fileUidSnapshot;
    private String fileNameSnapshot;
    private String referenceType;
    private Integer itemIndex;
    private Instant createdAt;
}
