package com.filemate.server.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.filemate.server.domain.po.FmCloudFileIndex;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface FmCloudFileIndexMapper extends BaseMapper<FmCloudFileIndex> {

    /**
     * 批量写入文件索引。调用方在进入这里前已经完成版本冲突校验，
     * 这里仅负责把一批最终状态一次性写入数据库。
     */
    @Insert("""
            <script>
            INSERT INTO fm_cloud_file_index (
                device_id, generation_id, file_uid, local_file_id, display_name,
                extension, mime_type, category, size_bytes, modified_at_millis,
                discovered_at_millis, first_seen_kind, source_type, parent_display_name,
                is_favorite, is_processed, is_present, note, content_sha256,
                metadata_hash, client_version, server_revision, deleted_at,
                first_synced_at, last_synced_at
            )
            VALUES
            <foreach collection="files" item="file" separator=",">
                (
                    #{file.deviceId}, #{file.generationId}, #{file.fileUid}, #{file.localFileId},
                    #{file.displayName}, #{file.extension}, #{file.mimeType}, #{file.category},
                    #{file.sizeBytes}, #{file.modifiedAtMillis}, #{file.discoveredAtMillis},
                    #{file.firstSeenKind}, #{file.sourceType}, #{file.parentDisplayName},
                    #{file.isFavorite}, #{file.isProcessed}, #{file.isPresent}, #{file.note},
                    #{file.contentSha256}, #{file.metadataHash}, #{file.clientVersion},
                    #{file.serverRevision}, #{file.deletedAt}, #{file.firstSyncedAt},
                    #{file.lastSyncedAt}
                )
            </foreach>
            ON DUPLICATE KEY UPDATE
                generation_id = VALUES(generation_id),
                local_file_id = VALUES(local_file_id),
                display_name = VALUES(display_name),
                extension = VALUES(extension),
                mime_type = VALUES(mime_type),
                category = VALUES(category),
                size_bytes = VALUES(size_bytes),
                modified_at_millis = VALUES(modified_at_millis),
                discovered_at_millis = VALUES(discovered_at_millis),
                first_seen_kind = VALUES(first_seen_kind),
                source_type = VALUES(source_type),
                parent_display_name = VALUES(parent_display_name),
                is_favorite = VALUES(is_favorite),
                is_processed = VALUES(is_processed),
                is_present = VALUES(is_present),
                note = VALUES(note),
                content_sha256 = VALUES(content_sha256),
                metadata_hash = VALUES(metadata_hash),
                client_version = VALUES(client_version),
                server_revision = VALUES(server_revision),
                deleted_at = VALUES(deleted_at),
                last_synced_at = VALUES(last_synced_at)
            </script>
            """)
    int batchUpsert(@Param("files") List<FmCloudFileIndex> files);
}
