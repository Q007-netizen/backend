package com.filemate.server.domain.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.Instant;

/**
 * 云端文件元数据副本。该实体刻意不包含 URI、绝对路径和文件正文。
 */
@Data
@TableName("fm_cloud_file_index")
public class FmCloudFileIndex {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long deviceId;
    private String generationId;// 文件生成 ID
    private String fileUid;
    private Long localFileId;
    private String displayName;
    private String extension;
    private String mimeType;
    private String category;
    private Long sizeBytes;
    private Long modifiedAtMillis;
    private Long discoveredAtMillis;
    private String firstSeenKind;
    private String sourceType;
    private String parentDisplayName;
    private Boolean isFavorite;
    private Boolean isProcessed;
    private Boolean isPresent;
    private String note;
    private String contentSha256;
    private String metadataHash;
    private Long clientVersion;
    private Long serverRevision;
    private Instant deletedAt;
    private Instant firstSyncedAt;
    private Instant lastSyncedAt;
    @TableField(fill = FieldFill.INSERT)
    private Instant createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;
}
