-- ============================================================================
-- FileMate 云端文件索引与增量同步
-- 数据库版本：V4
-- 目标数据库：MySQL 8.0.36+
-- 字符集：utf8mb4
--
-- 设计边界：
-- 1. Android Room 仍然是真实文件状态的数据源。
-- 2. 云端只保存 Agent 查询所需的文件元数据、活动摘要和虚拟分类关系。
-- 3. 禁止保存 content:// URI、手机绝对路径、Shizuku 路径和文件正文。
-- 4. file_uid 是 Android 生成的稳定 UUID；local_file_id 只作为调试/兼容快照。
-- 5. 首次基线导入使用 first_seen_kind=BASELINE，不得生成“新增文件”或收件箱事件。
-- 6. 删除采用墓碑字段 deleted_at/is_present，避免离线设备重新同步出已删除数据。
-- ============================================================================

SET NAMES utf8mb4;
SET time_zone = '+00:00';

-- ----------------------------------------------------------------------------
-- 1. 客户端设备与同步检查点
-- user_id 和 guest_id 必须且只能填写一个。
-- current_generation_id 在本地 Room 重建或重新建立索引基线时更换。
-- last_client_sequence 用于保证同一代次内的增量事件严格递增和幂等。
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS fm_client_device (
    id                      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据库主键',
    public_id               CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL
                            COMMENT '服务端和客户端共同使用的设备 UUID',
    user_id                 BIGINT UNSIGNED NULL COMMENT '固定账号 ID，与 guest_id 二选一',
    guest_id                BIGINT UNSIGNED NULL COMMENT '访客 ID，与 user_id 二选一',
    device_name             VARCHAR(120) NULL COMMENT '用户可读设备名称',
    platform                VARCHAR(20) NOT NULL DEFAULT 'ANDROID' COMMENT '客户端平台',
    app_version             VARCHAR(40) NULL COMMENT '最近同步时的 App 版本',
    current_generation_id   CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL
                            COMMENT '当前本地索引代次 UUID；Room 重建后必须更换',
    baseline_status         VARCHAR(16) NOT NULL DEFAULT 'NOT_STARTED'
                            COMMENT 'NOT_STARTED/UPLOADING/COMPLETED/FAILED',
    baseline_completed_at   DATETIME(3) NULL COMMENT '当前代次首次基线上传完成时间，UTC',
    last_client_sequence    BIGINT UNSIGNED NOT NULL DEFAULT 0
                            COMMENT '已接受的最大客户端增量序号',
    last_server_revision    BIGINT UNSIGNED NOT NULL DEFAULT 0
                            COMMENT '客户端已确认拉取的最大服务端变更版本',
    last_sync_at            DATETIME(3) NULL COMMENT '最近一次同步成功时间，UTC',
    last_full_reconcile_at  DATETIME(3) NULL COMMENT '最近一次完整差异校验时间，UTC',
    sync_enabled            TINYINT(1) NOT NULL DEFAULT 1 COMMENT '1=允许同步，0=暂停同步',
    revoked_at              DATETIME(3) NULL COMMENT '设备撤销时间，UTC',
    created_at              DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间，UTC',
    updated_at              DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                            ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '最后更新时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fm_client_device_public_id (public_id),
    KEY idx_fm_client_device_user (user_id, revoked_at, last_sync_at),
    KEY idx_fm_client_device_guest (guest_id, revoked_at, last_sync_at),
    KEY idx_fm_client_device_generation (current_generation_id),
    CONSTRAINT fk_fm_client_device_user
        FOREIGN KEY (user_id) REFERENCES fm_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_fm_client_device_guest
        FOREIGN KEY (guest_id) REFERENCES fm_guest_identity (id) ON DELETE CASCADE,
    CONSTRAINT chk_fm_client_device_owner CHECK (
        (user_id IS NOT NULL AND guest_id IS NULL)
        OR (user_id IS NULL AND guest_id IS NOT NULL)
    ),
    CONSTRAINT chk_fm_client_device_platform CHECK (platform IN ('ANDROID')),
    CONSTRAINT chk_fm_client_device_baseline CHECK (
        baseline_status IN ('NOT_STARTED', 'UPLOADING', 'COMPLETED', 'FAILED')
    ),
    CONSTRAINT chk_fm_client_device_sync_enabled CHECK (sync_enabled IN (0, 1))
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Android 设备身份、索引代次和同步检查点';

-- ----------------------------------------------------------------------------
-- 2. 云端文件索引
-- 本表不保存真实文件路径和文件内容。Agent 查询后仍需 Android 校验文件是否存在。
-- first_seen_kind=BASELINE 表示首次批量导入，不能被当作新下载文件。
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS fm_cloud_file_index (
    id                      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据库主键',
    device_id               BIGINT UNSIGNED NOT NULL COMMENT '所属 Android 设备',
    generation_id           CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL
                            COMMENT '产生该索引的本地数据库代次 UUID',
    file_uid                CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL
                            COMMENT 'Android 生成的稳定文件 UUID',
    local_file_id           BIGINT NULL COMMENT '当前 Room 自增 ID 快照，不作为云端身份',
    display_name            VARCHAR(255) NOT NULL COMMENT '文件显示名称',
    extension               VARCHAR(24) NULL COMMENT '小写扩展名，不含点',
    mime_type               VARCHAR(160) NULL COMMENT '文件 MIME 类型',
    category                VARCHAR(40) NOT NULL DEFAULT 'OTHER'
                            COMMENT 'DOCUMENT/PDF/WORD/EXCEL/PPT/TEXT/IMAGE/VIDEO/AUDIO/ARCHIVE/APK/CODE/OTHER',
    size_bytes              BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '文件大小，字节',
    modified_at_millis      BIGINT NOT NULL DEFAULT 0 COMMENT '手机文件修改时间，Unix 毫秒',
    discovered_at_millis    BIGINT NOT NULL DEFAULT 0 COMMENT 'FileMate 首次发现时间，Unix 毫秒',
    first_seen_kind         VARCHAR(16) NOT NULL DEFAULT 'BASELINE'
                            COMMENT 'BASELINE/INCREMENTAL/RESTORED',
    source_type             VARCHAR(20) NOT NULL DEFAULT 'OTHER'
                            COMMENT 'QQ/DOWNLOADS/DOCUMENTS/MEDIA_STORE/SAF/SHIZUKU/OTHER',
    parent_display_name     VARCHAR(120) NULL COMMENT '父目录展示名，不得保存完整路径',
    is_favorite             TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否收藏',
    is_processed            TINYINT(1) NOT NULL DEFAULT 1 COMMENT '下载收件箱是否已处理',
    is_present              TINYINT(1) NOT NULL DEFAULT 1 COMMENT '本地文件是否仍存在',
    note                    VARCHAR(500) NOT NULL DEFAULT '' COMMENT '用户文件备注',
    content_sha256          CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL
                            COMMENT '可选文件哈希；未计算时保持 NULL',
    metadata_hash           CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL
                            COMMENT '规范化元数据 SHA-256，用于跳过未变化记录',
    client_version          BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '客户端实体版本',
    server_revision         BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '最近服务端变更版本',
    deleted_at              DATETIME(3) NULL COMMENT '删除墓碑时间，NULL 表示有效',
    first_synced_at         DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                            COMMENT '首次上传时间，UTC',
    last_synced_at          DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                            COMMENT '最近一次客户端同步时间，UTC',
    created_at              DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间，UTC',
    updated_at              DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                            ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '最后更新时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fm_cloud_file_uid (device_id, file_uid),
    KEY idx_fm_cloud_file_generation (device_id, generation_id, is_present),
    KEY idx_fm_cloud_file_local_id (device_id, local_file_id),
    KEY idx_fm_cloud_file_category_time
        (device_id, is_present, category, modified_at_millis, id),
    KEY idx_fm_cloud_file_name (device_id, display_name),
    KEY idx_fm_cloud_file_favorite
        (device_id, is_present, is_favorite, modified_at_millis),
    KEY idx_fm_cloud_file_source
        (device_id, is_present, source_type, modified_at_millis),
    KEY idx_fm_cloud_file_deleted (device_id, deleted_at, id),
    KEY idx_fm_cloud_file_server_revision (device_id, server_revision),
    KEY idx_fm_cloud_file_content_sha256 (content_sha256),
    CONSTRAINT fk_fm_cloud_file_device
        FOREIGN KEY (device_id) REFERENCES fm_client_device (id) ON DELETE CASCADE,
    CONSTRAINT chk_fm_cloud_file_category CHECK (
        category IN (
            'DOCUMENT', 'PDF', 'WORD', 'EXCEL', 'PPT', 'TEXT',
            'IMAGE', 'VIDEO', 'AUDIO', 'ARCHIVE', 'APK', 'CODE', 'OTHER'
        )
    ),
    CONSTRAINT chk_fm_cloud_file_first_seen CHECK (
        first_seen_kind IN ('BASELINE', 'INCREMENTAL', 'RESTORED')
    ),
    CONSTRAINT chk_fm_cloud_file_source CHECK (
        source_type IN (
            'QQ', 'DOWNLOADS', 'DOCUMENTS', 'MEDIA_STORE',
            'SAF', 'SHIZUKU', 'OTHER'
        )
    ),
    CONSTRAINT chk_fm_cloud_file_favorite CHECK (is_favorite IN (0, 1)),
    CONSTRAINT chk_fm_cloud_file_processed CHECK (is_processed IN (0, 1)),
    CONSTRAINT chk_fm_cloud_file_present CHECK (is_present IN (0, 1))
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='供 Agent 查询的手机文件元数据副本';

-- ----------------------------------------------------------------------------
-- 3. Agent 消息与云端文件关联
-- 用于重新打开历史会话时恢复文件卡片，不必依赖 Android 当前内存状态。
-- file_index_id 删除后允许置空，并保留 file_uid/file_name 快照。
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS fm_message_file_ref (
    id                      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据库主键',
    message_id              BIGINT UNSIGNED NOT NULL COMMENT '关联 Assistant 消息 ID',
    device_id               BIGINT UNSIGNED NOT NULL COMMENT '文件所属 Android 设备',
    file_index_id           BIGINT UNSIGNED NULL COMMENT '当前云端文件索引，可为空',
    file_uid_snapshot       CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL
                            COMMENT '生成回答时的文件 UUID 快照',
    file_name_snapshot      VARCHAR(255) NOT NULL COMMENT '生成回答时的文件名快照',
    reference_type          VARCHAR(24) NOT NULL DEFAULT 'SEARCH_RESULT'
                            COMMENT 'SEARCH_RESULT/ACTIVITY_RESULT/OPERATION_TARGET',
    item_index              INT UNSIGNED NOT NULL COMMENT '消息中的展示顺序，从 0 开始',
    created_at              DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fm_message_file_ref_item (message_id, item_index),
    UNIQUE KEY uk_fm_message_file_ref_file (message_id, device_id, file_uid_snapshot),
    KEY idx_fm_message_file_ref_file (file_index_id, message_id),
    KEY idx_fm_message_file_ref_device (device_id, created_at),
    CONSTRAINT fk_fm_message_file_ref_message
        FOREIGN KEY (message_id) REFERENCES fm_message (id) ON DELETE CASCADE,
    CONSTRAINT fk_fm_message_file_ref_device
        FOREIGN KEY (device_id) REFERENCES fm_client_device (id) ON DELETE CASCADE,
    CONSTRAINT fk_fm_message_file_ref_file
        FOREIGN KEY (file_index_id) REFERENCES fm_cloud_file_index (id) ON DELETE SET NULL,
    CONSTRAINT chk_fm_message_file_ref_type CHECK (
        reference_type IN ('SEARCH_RESULT', 'ACTIVITY_RESULT', 'OPERATION_TARGET')
    )
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Agent 历史消息中的云端文件卡片关联';

-- ----------------------------------------------------------------------------
-- 4. 云端文件活动摘要
-- file_index_id 可为空：永久删除或历史迁移后仍允许保留活动事实，但不能继续执行操作。
-- detail 必须是脱敏摘要，不得包含真实路径、URI 或文件正文。
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS fm_cloud_file_activity (
    id                      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据库主键',
    device_id               BIGINT UNSIGNED NOT NULL COMMENT '所属 Android 设备',
    generation_id           CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL
                            COMMENT '活动产生时的本地数据库代次 UUID',
    activity_uid            CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL
                            COMMENT 'Android 生成的活动幂等 UUID',
    file_index_id           BIGINT UNSIGNED NULL COMMENT '关联云端文件索引，可为空',
    file_uid_snapshot       CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL
                            COMMENT '文件 UUID 快照',
    file_name_snapshot      VARCHAR(255) NOT NULL COMMENT '活动发生时的文件名快照',
    action_type             VARCHAR(32) NOT NULL
                            COMMENT 'NEW/MODIFIED/OPENED/FAVORITED/UNFAVORITED/PROCESSED/RENAMED/MOVED/TRASHED/RESTORED/PERMANENTLY_DELETED/ARCHIVE_PREVIEWED',
    source_type             VARCHAR(20) NOT NULL DEFAULT 'FILEMATE'
                            COMMENT 'QQ/DOWNLOADS/DOCUMENTS/AGENT/MANUAL/SCAN/FILEMATE',
    detail                  VARCHAR(500) NOT NULL DEFAULT '' COMMENT '脱敏活动摘要',
    occurred_at_millis      BIGINT NOT NULL COMMENT '手机端活动发生时间，Unix 毫秒',
    client_version          BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '客户端实体版本',
    server_revision         BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '最近服务端变更版本',
    deleted_at              DATETIME(3) NULL COMMENT '活动删除墓碑时间，UTC',
    created_at              DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间，UTC',
    updated_at              DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                            ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '最后更新时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fm_cloud_activity_uid (device_id, activity_uid),
    KEY idx_fm_cloud_activity_time (device_id, occurred_at_millis, id),
    KEY idx_fm_cloud_activity_action
        (device_id, action_type, occurred_at_millis, id),
    KEY idx_fm_cloud_activity_source
        (device_id, source_type, occurred_at_millis, id),
    KEY idx_fm_cloud_activity_file (file_index_id, occurred_at_millis),
    KEY idx_fm_cloud_activity_revision (device_id, server_revision),
    CONSTRAINT fk_fm_cloud_activity_device
        FOREIGN KEY (device_id) REFERENCES fm_client_device (id) ON DELETE CASCADE,
    CONSTRAINT fk_fm_cloud_activity_file
        FOREIGN KEY (file_index_id) REFERENCES fm_cloud_file_index (id) ON DELETE SET NULL,
    CONSTRAINT chk_fm_cloud_activity_action CHECK (
        action_type IN (
            'NEW', 'MODIFIED', 'OPENED', 'FAVORITED', 'UNFAVORITED',
            'PROCESSED', 'RENAMED', 'MOVED', 'TRASHED', 'RESTORED',
            'PERMANENTLY_DELETED', 'ARCHIVE_PREVIEWED'
        )
    ),
    CONSTRAINT chk_fm_cloud_activity_source CHECK (
        source_type IN (
            'QQ', 'DOWNLOADS', 'DOCUMENTS', 'AGENT',
            'MANUAL', 'SCAN', 'FILEMATE'
        )
    )
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='供 Agent 查询的文件活动时间线摘要';

-- ----------------------------------------------------------------------------
-- 5. 云端虚拟分类
-- 分类属于单台设备的本地文件集合；后端只同步名称和展示属性。
-- 同名分类删除后应通过恢复原记录重新启用，避免创建重复分类身份。
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS fm_cloud_virtual_category (
    id                      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据库主键',
    device_id               BIGINT UNSIGNED NOT NULL COMMENT '所属 Android 设备',
    generation_id           CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL
                            COMMENT '分类产生时的本地数据库代次 UUID',
    category_uid            CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL
                            COMMENT 'Android 生成的稳定分类 UUID',
    name                    VARCHAR(120) NOT NULL COMMENT '分类名称',
    color_token             VARCHAR(32) NULL COMMENT '客户端预定义颜色标识',
    icon_token              VARCHAR(32) NULL COMMENT '客户端预定义图标标识',
    sort_order              INT NOT NULL DEFAULT 0 COMMENT '客户端展示顺序',
    client_version          BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '客户端实体版本',
    server_revision         BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '最近服务端变更版本',
    deleted_at              DATETIME(3) NULL COMMENT '删除墓碑时间，UTC',
    created_at              DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间，UTC',
    updated_at              DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                            ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '最后更新时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fm_cloud_category_uid (device_id, category_uid),
    UNIQUE KEY uk_fm_cloud_category_name (device_id, name),
    KEY idx_fm_cloud_category_list (device_id, deleted_at, sort_order, id),
    KEY idx_fm_cloud_category_revision (device_id, server_revision),
    CONSTRAINT fk_fm_cloud_category_device
        FOREIGN KEY (device_id) REFERENCES fm_client_device (id) ON DELETE CASCADE
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='同步到云端的虚拟文件分类';

-- ----------------------------------------------------------------------------
-- 6. 虚拟分类与文件关系
-- is_active=0 表示移出分类的关系墓碑，保证离线重试不会把关系错误恢复。
-- 服务层必须校验 category_id 与 file_index_id 属于同一个 device_id。
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS fm_cloud_virtual_category_file (
    id                      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据库主键',
    category_id             BIGINT UNSIGNED NOT NULL COMMENT '虚拟分类 ID',
    file_index_id           BIGINT UNSIGNED NOT NULL COMMENT '云端文件索引 ID',
    relation_uid            CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL
                            COMMENT 'Android 生成的关系幂等 UUID',
    is_active               TINYINT(1) NOT NULL DEFAULT 1 COMMENT '1=当前属于分类，0=关系墓碑',
    client_version          BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '客户端实体版本',
    server_revision         BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '最近服务端变更版本',
    assigned_at             DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                            COMMENT '加入分类时间，UTC',
    removed_at              DATETIME(3) NULL COMMENT '移出分类时间，UTC',
    created_at              DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间，UTC',
    updated_at              DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                            ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '最后更新时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fm_cloud_category_file (category_id, file_index_id),
    UNIQUE KEY uk_fm_cloud_category_relation_uid (relation_uid),
    KEY idx_fm_cloud_category_file_active (category_id, is_active, file_index_id),
    KEY idx_fm_cloud_file_category_active (file_index_id, is_active, category_id),
    KEY idx_fm_cloud_category_file_revision (server_revision),
    CONSTRAINT fk_fm_cloud_category_file_category
        FOREIGN KEY (category_id) REFERENCES fm_cloud_virtual_category (id) ON DELETE CASCADE,
    CONSTRAINT fk_fm_cloud_category_file_file
        FOREIGN KEY (file_index_id) REFERENCES fm_cloud_file_index (id) ON DELETE CASCADE,
    CONSTRAINT chk_fm_cloud_category_file_active CHECK (is_active IN (0, 1))
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='虚拟分类与云端文件索引的同步关系';

-- ----------------------------------------------------------------------------
-- 7. 同步变更幂等日志
-- id 同时作为单调递增的 server_revision。业务表写入和本日志必须处于同一事务。
-- 不保存完整同步 payload，只保存哈希和处理结果，减少隐私数据重复落库。
-- 可按运维策略清理已确认且超过保留期的 APPLIED/IGNORED 记录。
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS fm_sync_change_log (
    id                      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT
                            COMMENT '服务端单调递增变更版本 server_revision',
    device_id               BIGINT UNSIGNED NOT NULL COMMENT '发起同步的 Android 设备',
    generation_id           CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL
                            COMMENT '本地数据库代次 UUID',
    client_change_id        CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL
                            COMMENT 'Android 为本次变更生成的幂等 UUID',
    client_sequence         BIGINT UNSIGNED NOT NULL COMMENT '同一设备代次内严格递增的序号',
    entity_type             VARCHAR(24) NOT NULL
                            COMMENT 'FILE/ACTIVITY/CATEGORY/CATEGORY_FILE/DEVICE',
    entity_uid              CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL
                            COMMENT '发生变化的客户端实体 UUID',
    operation_type          VARCHAR(16) NOT NULL COMMENT 'UPSERT/DELETE/BASELINE',
    payload_hash            CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL
                            COMMENT '规范化请求体 SHA-256，不保存完整请求体',
    result_status           VARCHAR(16) NOT NULL DEFAULT 'APPLIED'
                            COMMENT 'APPLIED/IGNORED/CONFLICT/REJECTED',
    error_code              VARCHAR(64) NULL COMMENT '失败或冲突时的归一化错误码',
    received_at             DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                            COMMENT '服务端接收时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fm_sync_change_id
        (device_id, generation_id, client_change_id),
    UNIQUE KEY uk_fm_sync_change_sequence
        (device_id, generation_id, client_sequence),
    KEY idx_fm_sync_change_entity (device_id, entity_type, entity_uid, id),
    KEY idx_fm_sync_change_result (result_status, received_at, id),
    CONSTRAINT fk_fm_sync_change_device
        FOREIGN KEY (device_id) REFERENCES fm_client_device (id) ON DELETE CASCADE,
    CONSTRAINT chk_fm_sync_change_entity CHECK (
        entity_type IN ('FILE', 'ACTIVITY', 'CATEGORY', 'CATEGORY_FILE', 'DEVICE')
    ),
    CONSTRAINT chk_fm_sync_change_operation CHECK (
        operation_type IN ('UPSERT', 'DELETE', 'BASELINE')
    ),
    CONSTRAINT chk_fm_sync_change_result CHECK (
        result_status IN ('APPLIED', 'IGNORED', 'CONFLICT', 'REJECTED')
    )
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='云端索引增量同步的幂等、版本和冲突审计日志';

-- ----------------------------------------------------------------------------
-- 8. 扩展 Agent 计划项目的稳定文件身份
-- 原 local_file_id 可能在 Room 重建后变化，因此云端计划同时保存 device_id + file_uid。
-- 现有客户端仍可继续只使用 local_file_id；新客户端优先使用 file_uid 映射当前本地记录。
-- ----------------------------------------------------------------------------
ALTER TABLE fm_agent_plan_item
    MODIFY COLUMN local_file_id BIGINT NULL
        COMMENT 'Android Room 当前本地 ID 快照，可能因重建数据库而变化',
    ADD COLUMN device_id BIGINT UNSIGNED NULL
        COMMENT '目标文件所属 Android 设备'
        AFTER local_file_id,
    ADD COLUMN file_uid CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL
        COMMENT 'Android 生成的稳定文件 UUID'
        AFTER device_id,
    ADD UNIQUE KEY uk_fm_agent_plan_file_uid (plan_id, device_id, file_uid),
    ADD KEY idx_fm_agent_plan_item_device_file (device_id, file_uid),
    ADD CONSTRAINT fk_fm_agent_plan_item_device
        FOREIGN KEY (device_id) REFERENCES fm_client_device (id) ON DELETE SET NULL;

-- ============================================================================
-- 同步事务要求（由 Spring Boot 服务实现）
-- ============================================================================
-- 1. 先按 device_id + generation_id + client_change_id 查询幂等记录。
-- 2. 不存在时锁定 fm_client_device，并校验 client_sequence。
-- 3. 写入 fm_sync_change_log，取得其自增 id 作为 server_revision。
-- 4. 更新对应业务表，并将 server_revision 写入业务记录。
-- 5. 更新 fm_client_device.last_client_sequence 和 last_sync_at。
-- 6. 上述步骤必须在同一个数据库事务内完成。
-- 7. 新 generation 的旧文件只能在新基线 COMPLETED 后批量标记为 is_present=0；
--    不得在基线上传中途删除旧代次数据。
-- ============================================================================
