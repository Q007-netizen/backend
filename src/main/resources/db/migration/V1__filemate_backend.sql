-- ============================================================================
-- FileMate 后端数据库初始化脚本
-- 数据库版本：V1
-- 目标数据库：MySQL 8.0.36+
-- 字符集：utf8mb4
-- 说明：本脚本可直接作为 Flyway 的 V1__filemate_backend.sql 使用。
--       数据库和应用账号应由运维预先创建，本脚本不包含真实密码、API Key 或 JWT。
-- ============================================================================

SET NAMES utf8mb4;
SET time_zone = '+00:00';

-- ----------------------------------------------------------------------------
-- 1. 固定登录账号
-- 不开放注册接口。密码只保存 BCrypt 哈希，禁止保存明文密码。
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS fm_user (
    id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据库主键',
    username            VARCHAR(64) NOT NULL COMMENT '登录账号，忽略大小写且全局唯一',
    password_hash       VARCHAR(100) NOT NULL COMMENT 'BCrypt 密码哈希',
    display_name        VARCHAR(80) NOT NULL COMMENT '前端展示名称',
    status              VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' COMMENT '账号状态：ACTIVE/LOCKED/DISABLED',
    failed_login_count  INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '连续登录失败次数',
    locked_until        DATETIME(3) NULL COMMENT '临时锁定截止时间，UTC',
    last_login_at       DATETIME(3) NULL COMMENT '最后成功登录时间，UTC',
    created_at          DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间，UTC',
    updated_at          DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '最后更新时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fm_user_username (username),
    KEY idx_fm_user_status (status),
    CONSTRAINT chk_fm_user_status CHECK (status IN ('ACTIVE', 'LOCKED', 'DISABLED'))
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='FileMate 固定登录账号';

-- ----------------------------------------------------------------------------
-- 2. 匿名访客身份
-- installation_hash = SHA-256(installationId + 服务端 Pepper)。
-- 不保存 Android ID、IMEI、手机号或 installationId 明文。
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS fm_guest_identity (
    id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据库主键',
    installation_hash   CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '安装标识加 Pepper 后的 SHA-256',
    display_name        VARCHAR(80) NOT NULL DEFAULT '访客' COMMENT '访客展示名称',
    status              VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态：ACTIVE/DISABLED',
    first_seen_at       DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '首次出现时间，UTC',
    last_seen_at        DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '最后活跃时间，UTC',
    created_at          DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间，UTC',
    updated_at          DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '最后更新时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fm_guest_installation_hash (installation_hash),
    KEY idx_fm_guest_status_last_seen (status, last_seen_at),
    CONSTRAINT chk_fm_guest_status CHECK (status IN ('ACTIVE', 'DISABLED'))
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='不登录用户的匿名身份';

-- ----------------------------------------------------------------------------
-- 3. Refresh Token
-- 只保存 Token 的 SHA-256 哈希。每次刷新都必须轮换并撤销旧 Token。
-- user_id 和 guest_id 必须且只能填写一个。
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS fm_refresh_token (
    id                      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据库主键',
    user_id                 BIGINT UNSIGNED NULL COMMENT '固定账号 ID，与 guest_id 二选一',
    guest_id                BIGINT UNSIGNED NULL COMMENT '访客 ID，与 user_id 二选一',
    token_hash              CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'Refresh Token 的 SHA-256',
    token_family_id         CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'Token 轮换家族 UUID，用于重放检测',
    device_name             VARCHAR(120) NULL COMMENT '用户可读的设备名称',
    client_version          VARCHAR(40) NULL COMMENT '客户端版本，例如 android/0.1.0(1)',
    expires_at              DATETIME(3) NOT NULL COMMENT '过期时间，UTC',
    last_used_at            DATETIME(3) NULL COMMENT '最后使用时间，UTC',
    revoked_at              DATETIME(3) NULL COMMENT '撤销时间，NULL 表示尚未撤销',
    revoke_reason           VARCHAR(40) NULL COMMENT '撤销原因：ROTATED/LOGOUT/REPLAY/ADMIN',
    replaced_by_token_hash  CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '轮换后的新 Token 哈希',
    created_at              DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fm_refresh_token_hash (token_hash),
    KEY idx_fm_refresh_user_active (user_id, revoked_at, expires_at),
    KEY idx_fm_refresh_guest_active (guest_id, revoked_at, expires_at),
    KEY idx_fm_refresh_family (token_family_id),
    CONSTRAINT fk_fm_refresh_user FOREIGN KEY (user_id) REFERENCES fm_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_fm_refresh_guest FOREIGN KEY (guest_id) REFERENCES fm_guest_identity (id) ON DELETE CASCADE,
    CONSTRAINT chk_fm_refresh_owner CHECK (
        (user_id IS NOT NULL AND guest_id IS NULL)
        OR (user_id IS NULL AND guest_id IS NOT NULL)
    )
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='账号和访客的 Refresh Token 哈希';

-- ----------------------------------------------------------------------------
-- 4. Agent 对话
-- user_id 和 guest_id 必须且只能填写一个。public_id 暴露给客户端，数据库自增 ID 不外露。
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS fm_conversation (
    id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据库主键',
    public_id           CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '客户端可见的对话 UUID',
    user_id             BIGINT UNSIGNED NULL COMMENT '固定账号 ID，与 guest_id 二选一',
    guest_id            BIGINT UNSIGNED NULL COMMENT '访客 ID，与 user_id 二选一',
    title               VARCHAR(200) NOT NULL DEFAULT '新对话' COMMENT '对话标题',
    model               VARCHAR(64) NOT NULL COMMENT '当前对话使用的模型名称',
    status              VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态：ACTIVE/ARCHIVED',
    summary_text        MEDIUMTEXT NULL COMMENT '后端生成的会话摘要，用于长对话压缩上下文',
    message_count       INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '未删除消息数量缓存',
    attachment_count    INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '未删除附件数量缓存',
    last_message_at     DATETIME(3) NULL COMMENT '最后消息时间，UTC',
    deleted_at          DATETIME(3) NULL COMMENT '软删除时间，NULL 表示可见',
    created_at          DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间，UTC',
    updated_at          DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '最后更新时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fm_conversation_public_id (public_id),
    KEY idx_fm_conversation_user_list (user_id, deleted_at, last_message_at, id),
    KEY idx_fm_conversation_guest_list (guest_id, deleted_at, last_message_at, id),
    CONSTRAINT fk_fm_conversation_user FOREIGN KEY (user_id) REFERENCES fm_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_fm_conversation_guest FOREIGN KEY (guest_id) REFERENCES fm_guest_identity (id) ON DELETE CASCADE,
    CONSTRAINT chk_fm_conversation_owner CHECK (
        (user_id IS NOT NULL AND guest_id IS NULL)
        OR (user_id IS NULL AND guest_id IS NOT NULL)
    ),
    CONSTRAINT chk_fm_conversation_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Agent 多轮对话';

-- ----------------------------------------------------------------------------
-- 5. 对话消息
-- client_message_id 用于 Android 断线重试幂等。服务端生成的消息可为 NULL。
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS fm_message (
    id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据库主键',
    public_id           CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '客户端可见的消息 UUID',
    conversation_id     BIGINT UNSIGNED NOT NULL COMMENT '所属对话 ID',
    client_message_id   CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT 'Android 生成的幂等 UUID',
    role                VARCHAR(16) NOT NULL COMMENT '角色：SYSTEM/USER/ASSISTANT/TOOL',
    content_type        VARCHAR(16) NOT NULL DEFAULT 'TEXT' COMMENT '内容类型：TEXT/MARKDOWN/JSON',
    content             LONGTEXT NOT NULL COMMENT '消息正文；属于用户隐私，禁止写入应用日志',
    status              VARCHAR(16) NOT NULL DEFAULT 'COMPLETED' COMMENT '状态：PENDING/STREAMING/COMPLETED/FAILED/CANCELLED',
    model               VARCHAR(64) NULL COMMENT 'Assistant 消息使用的模型',
    provider_message_id VARCHAR(120) NULL COMMENT 'AI 供应商返回的请求/消息 ID',
    prompt_tokens       INT UNSIGNED NULL COMMENT '输入 Token 数',
    completion_tokens   INT UNSIGNED NULL COMMENT '输出 Token 数',
    total_tokens        INT UNSIGNED NULL COMMENT '总 Token 数',
    latency_ms          INT UNSIGNED NULL COMMENT '模型端到端耗时毫秒',
    finish_reason       VARCHAR(40) NULL COMMENT '模型结束原因',
    error_code          VARCHAR(64) NULL COMMENT '失败时的内部错误码',
    error_message       VARCHAR(500) NULL COMMENT '脱敏后的失败信息',
    deleted_at          DATETIME(3) NULL COMMENT '软删除时间，NULL 表示可见；对话删除时同步标记',
    created_at          DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间，UTC',
    updated_at          DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '最后更新时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fm_message_public_id (public_id),
    UNIQUE KEY uk_fm_message_client_id (conversation_id, client_message_id),
    KEY idx_fm_message_conversation_page (conversation_id, created_at, id),
    KEY idx_fm_message_deleted (deleted_at),
    KEY idx_fm_message_status (status, updated_at),
    CONSTRAINT fk_fm_message_conversation FOREIGN KEY (conversation_id)
        REFERENCES fm_conversation (id),
    CONSTRAINT chk_fm_message_role CHECK (role IN ('SYSTEM', 'USER', 'ASSISTANT', 'TOOL')),
    CONSTRAINT chk_fm_message_content_type CHECK (content_type IN ('TEXT', 'MARKDOWN', 'JSON')),
    CONSTRAINT chk_fm_message_status CHECK (
        status IN ('PENDING', 'STREAMING', 'COMPLETED', 'FAILED', 'CANCELLED')
    )
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='对话中的用户、Agent 和工具消息';

-- ----------------------------------------------------------------------------
-- 6. 用户主动上传的附件
-- 原始二进制文件存储在文件系统/对象存储，数据库只保存 storage_key 和解析结果元数据。
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS fm_attachment (
    id                      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据库主键',
    public_id               CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '客户端可见的附件 UUID',
    conversation_id         BIGINT UNSIGNED NOT NULL COMMENT '所属对话 ID',
    message_id              BIGINT UNSIGNED NULL COMMENT '最终引用该附件的用户消息 ID，可在上传后补写',
    client_attachment_id    CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'Android 生成的上传幂等 UUID',
    original_name           VARCHAR(255) NOT NULL COMMENT '原始文件名，仅用于展示，不能作为物理路径',
    storage_key             VARCHAR(500) NOT NULL COMMENT '随机生成的相对存储键',
    declared_mime_type      VARCHAR(160) NULL COMMENT '客户端声明的 MIME',
    detected_mime_type      VARCHAR(160) NULL COMMENT 'Tika 实际探测的 MIME',
    extension               VARCHAR(24) NULL COMMENT '小写扩展名，不含点',
    size_bytes              BIGINT UNSIGNED NOT NULL COMMENT '原始文件字节数',
    sha256                  CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '原始文件 SHA-256',
    parse_status            VARCHAR(20) NOT NULL DEFAULT 'QUEUED' COMMENT 'QUEUED/PARSING/READY/TRUNCATED/UNSUPPORTED/FAILED/DELETED',
    parse_error_code        VARCHAR(64) NULL COMMENT '解析失败错误码',
    parse_error_message     VARCHAR(500) NULL COMMENT '脱敏后的解析失败原因',
    extracted_char_count    INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '成功提取字符数',
    chunk_count             INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '正文分段数量',
    summary_text            MEDIUMTEXT NULL COMMENT '附件摘要或截断摘要',
    parsed_at               DATETIME(3) NULL COMMENT '解析完成时间，UTC',
    expires_at              DATETIME(3) NULL COMMENT '原始文件计划清理时间，NULL 表示随对话保留',
    deleted_at              DATETIME(3) NULL COMMENT '逻辑删除时间，UTC',
    created_at              DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间，UTC',
    updated_at              DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                            ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '最后更新时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fm_attachment_public_id (public_id),
    UNIQUE KEY uk_fm_attachment_storage_key (storage_key),
    UNIQUE KEY uk_fm_attachment_client_id (conversation_id, client_attachment_id),
    KEY idx_fm_attachment_conversation (conversation_id, deleted_at, created_at),
    KEY idx_fm_attachment_message (message_id),
    KEY idx_fm_attachment_parse_queue (parse_status, created_at),
    KEY idx_fm_attachment_cleanup (deleted_at, expires_at),
    KEY idx_fm_attachment_sha256 (sha256),
    CONSTRAINT fk_fm_attachment_conversation FOREIGN KEY (conversation_id)
        REFERENCES fm_conversation (id) ON DELETE CASCADE,
    CONSTRAINT fk_fm_attachment_message FOREIGN KEY (message_id)
        REFERENCES fm_message (id) ON DELETE SET NULL,
    CONSTRAINT chk_fm_attachment_parse_status CHECK (
        parse_status IN ('QUEUED', 'PARSING', 'READY', 'TRUNCATED', 'UNSUPPORTED', 'FAILED', 'DELETED')
    )
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='用户主动发送给 Agent 的附件';

-- ----------------------------------------------------------------------------
-- 7. 附件正文分段
-- P0 按顺序拼接或选择分段；P2 可在此基础上增加 embedding/vector_id。
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS fm_attachment_chunk (
    id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据库主键',
    attachment_id       BIGINT UNSIGNED NOT NULL COMMENT '所属附件 ID',
    chunk_index         INT UNSIGNED NOT NULL COMMENT '从 0 开始的分段序号',
    heading             VARCHAR(500) NULL COMMENT '页码、工作表、幻灯片或章节标识',
    content             MEDIUMTEXT NOT NULL COMMENT '清洗后的分段正文',
    char_start          INT UNSIGNED NULL COMMENT '在完整提取正文中的起始字符位置',
    char_end            INT UNSIGNED NULL COMMENT '在完整提取正文中的结束字符位置',
    estimated_tokens    INT UNSIGNED NULL COMMENT '估算 Token 数，用于上下文预算',
    content_hash        CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '分段正文 SHA-256',
    created_at          DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fm_attachment_chunk_index (attachment_id, chunk_index),
    KEY idx_fm_attachment_chunk_hash (content_hash),
    CONSTRAINT fk_fm_attachment_chunk_attachment FOREIGN KEY (attachment_id)
        REFERENCES fm_attachment (id) ON DELETE CASCADE
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='附件解析后的正文分段';

-- ----------------------------------------------------------------------------
-- 8. Agent 文件操作计划
-- 模型只能创建计划，不能直接执行手机文件操作。
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS fm_agent_plan (
    id                      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据库主键',
    public_id               CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '客户端可见的计划 UUID',
    conversation_id         BIGINT UNSIGNED NOT NULL COMMENT '所属对话 ID',
    source_message_id       BIGINT UNSIGNED NULL COMMENT '触发计划的用户消息 ID',
    assistant_message_id    BIGINT UNSIGNED NULL COMMENT '返回计划的 Assistant 消息 ID',
    action_type             VARCHAR(40) NOT NULL COMMENT 'SEARCH/RENAME/MOVE/MOVE_TO_TRASH/TOGGLE_FAVORITE/ADD_TO_VIRTUAL_CATEGORY/REMOVE_FROM_VIRTUAL_CATEGORY/CLEANUP_SUGGESTION/ANSWER_ONLY',
    summary                 VARCHAR(500) NOT NULL COMMENT '面向用户的计划摘要',
    reason                  TEXT NULL COMMENT '模型给出的匹配或规划原因',
    parameters_json         JSON NULL COMMENT '目标名称、目录提示、分类 ID 等结构化参数',
    requires_confirmation   TINYINT(1) NOT NULL DEFAULT 1 COMMENT '1=必须确认，0=可直接展示结果',
    status                  VARCHAR(24) NOT NULL DEFAULT 'PROPOSED' COMMENT 'PROPOSED/CONFIRMED/REJECTED/EXECUTING/SUCCEEDED/PARTIAL_SUCCESS/FAILED/EXPIRED',
    expires_at              DATETIME(3) NOT NULL COMMENT '计划过期时间，UTC',
    decided_at              DATETIME(3) NULL COMMENT '用户确认或拒绝时间，UTC',
    executed_at             DATETIME(3) NULL COMMENT '本地执行完成时间，UTC',
    result_summary          TEXT NULL COMMENT 'Android 回传的执行结果摘要',
    created_at              DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间，UTC',
    updated_at              DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                            ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '最后更新时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fm_agent_plan_public_id (public_id),
    KEY idx_fm_agent_plan_conversation (conversation_id, created_at),
    KEY idx_fm_agent_plan_status_expiry (status, expires_at),
    KEY idx_fm_agent_plan_source_message (source_message_id),
    CONSTRAINT fk_fm_agent_plan_conversation FOREIGN KEY (conversation_id)
        REFERENCES fm_conversation (id) ON DELETE CASCADE,
    CONSTRAINT fk_fm_agent_plan_source_message FOREIGN KEY (source_message_id)
        REFERENCES fm_message (id) ON DELETE SET NULL,
    CONSTRAINT fk_fm_agent_plan_assistant_message FOREIGN KEY (assistant_message_id)
        REFERENCES fm_message (id) ON DELETE SET NULL,
    CONSTRAINT chk_fm_agent_plan_confirm CHECK (requires_confirmation IN (0, 1)),
    CONSTRAINT chk_fm_agent_plan_action CHECK (
        action_type IN (
            'SEARCH', 'RENAME', 'MOVE', 'MOVE_TO_TRASH', 'TOGGLE_FAVORITE',
            'ADD_TO_VIRTUAL_CATEGORY', 'REMOVE_FROM_VIRTUAL_CATEGORY',
            'CLEANUP_SUGGESTION', 'ANSWER_ONLY'
        )
    ),
    CONSTRAINT chk_fm_agent_plan_status CHECK (
        status IN (
            'PROPOSED', 'CONFIRMED', 'REJECTED', 'EXECUTING',
            'SUCCEEDED', 'PARTIAL_SUCCESS', 'FAILED', 'EXPIRED'
        )
    )
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Agent 生成并等待 Android 确认的文件操作计划';

-- ----------------------------------------------------------------------------
-- 9. 计划中的逐文件项目及执行结果
-- local_file_id 是 Android Room 的本地 ID，仅对发起计划的设备有意义。
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS fm_agent_plan_item (
    id                      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据库主键',
    plan_id                 BIGINT UNSIGNED NOT NULL COMMENT '所属计划 ID',
    item_index              INT UNSIGNED NOT NULL COMMENT '计划内顺序，从 0 开始',
    local_file_id           BIGINT NOT NULL COMMENT 'Android Room IndexedFile.id',
    display_name_snapshot   VARCHAR(255) NULL COMMENT '生成计划时的文件名快照',
    parameters_json         JSON NULL COMMENT '该文件独有的新名称等参数',
    execution_status        VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SUCCESS/FAILED/SKIPPED',
    error_code              VARCHAR(64) NULL COMMENT 'Android 回传的失败码',
    error_message           VARCHAR(500) NULL COMMENT 'Android 回传的脱敏失败原因',
    executed_at             DATETIME(3) NULL COMMENT '该项目执行时间，UTC',
    created_at              DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间，UTC',
    updated_at              DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                            ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '最后更新时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fm_agent_plan_item_index (plan_id, item_index),
    UNIQUE KEY uk_fm_agent_plan_local_file (plan_id, local_file_id),
    CONSTRAINT fk_fm_agent_plan_item_plan FOREIGN KEY (plan_id)
        REFERENCES fm_agent_plan (id) ON DELETE CASCADE,
    CONSTRAINT chk_fm_agent_plan_item_status CHECK (
        execution_status IN ('PENDING', 'SUCCESS', 'FAILED', 'SKIPPED')
    )
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Agent 计划中的本地文件及逐项执行结果';

-- ----------------------------------------------------------------------------
-- 10. AI 调用用量审计
-- 不保存 API Key、Prompt 或文件正文。key_source 仅记录 Key 来源类型。
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS fm_api_usage_log (
    id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据库主键',
    request_id          CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '服务端 RequestId',
    user_id             BIGINT UNSIGNED NULL COMMENT '固定账号 ID，可为空',
    guest_id            BIGINT UNSIGNED NULL COMMENT '访客 ID，可为空',
    conversation_id     BIGINT UNSIGNED NULL COMMENT '关联对话 ID',
    message_id          BIGINT UNSIGNED NULL COMMENT '关联 Assistant 消息 ID',
    provider            VARCHAR(32) NOT NULL DEFAULT 'DEEPSEEK' COMMENT 'AI 供应商',
    model               VARCHAR(64) NOT NULL COMMENT '模型名称',
    operation_type      VARCHAR(32) NOT NULL COMMENT 'CHAT/PLAN/SUMMARIZE/ATTACHMENT_SUMMARY',
    key_source          VARCHAR(20) NOT NULL COMMENT 'SERVER/USER_PROVIDED，只记录来源不记录 Key',
    status              VARCHAR(16) NOT NULL COMMENT 'SUCCESS/FAILED/CANCELLED',
    prompt_tokens       INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '输入 Token 数',
    completion_tokens   INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '输出 Token 数',
    total_tokens        INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '总 Token 数',
    latency_ms          INT UNSIGNED NULL COMMENT '调用耗时毫秒',
    provider_request_id VARCHAR(120) NULL COMMENT 'DeepSeek 返回的请求 ID',
    error_code          VARCHAR(64) NULL COMMENT '归一化错误码',
    created_at          DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间，UTC',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fm_api_usage_request (request_id),
    KEY idx_fm_api_usage_user_time (user_id, created_at),
    KEY idx_fm_api_usage_guest_time (guest_id, created_at),
    KEY idx_fm_api_usage_model_time (model, created_at),
    KEY idx_fm_api_usage_status_time (status, created_at),
    CONSTRAINT fk_fm_api_usage_user FOREIGN KEY (user_id) REFERENCES fm_user (id) ON DELETE SET NULL,
    CONSTRAINT fk_fm_api_usage_guest FOREIGN KEY (guest_id) REFERENCES fm_guest_identity (id) ON DELETE SET NULL,
    CONSTRAINT fk_fm_api_usage_conversation FOREIGN KEY (conversation_id)
        REFERENCES fm_conversation (id) ON DELETE SET NULL,
    CONSTRAINT fk_fm_api_usage_message FOREIGN KEY (message_id)
        REFERENCES fm_message (id) ON DELETE SET NULL,
    CONSTRAINT chk_fm_api_usage_key_source CHECK (key_source IN ('SERVER', 'USER_PROVIDED')),
    CONSTRAINT chk_fm_api_usage_status CHECK (status IN ('SUCCESS', 'FAILED', 'CANCELLED'))
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='不含敏感正文和 Key 的 AI 用量审计';

-- ----------------------------------------------------------------------------
-- 11. 登录审计
-- username_masked 只能保存脱敏账号；IP 和 User-Agent 只保存哈希。
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS fm_auth_audit (
    id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据库主键',
    request_id          CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '服务端 RequestId',
    user_id             BIGINT UNSIGNED NULL COMMENT '登录成功或可识别时的账号 ID',
    username_masked     VARCHAR(80) NULL COMMENT '脱敏后的登录名',
    event_type          VARCHAR(24) NOT NULL COMMENT 'LOGIN_SUCCESS/LOGIN_FAILED/LOGOUT/REFRESH/REFRESH_REPLAY',
    failure_code        VARCHAR(64) NULL COMMENT '失败原因分类，不记录密码',
    ip_hash             CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT 'IP 加 Pepper 后的 SHA-256',
    user_agent_hash     CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT 'User-Agent SHA-256',
    created_at          DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '发生时间，UTC',
    PRIMARY KEY (id),
    KEY idx_fm_auth_audit_user_time (user_id, created_at),
    KEY idx_fm_auth_audit_event_time (event_type, created_at),
    CONSTRAINT fk_fm_auth_audit_user FOREIGN KEY (user_id) REFERENCES fm_user (id) ON DELETE SET NULL,
    CONSTRAINT chk_fm_auth_audit_event CHECK (
        event_type IN ('LOGIN_SUCCESS', 'LOGIN_FAILED', 'LOGOUT', 'REFRESH', 'REFRESH_REPLAY')
    )
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='不包含密码和 Token 的鉴权审计记录';

-- ============================================================================
-- 固定账号初始化说明
-- ============================================================================
-- 账号由运维手动插入，密码必须提前使用 BCryptPasswordEncoder(12) 离线生成哈希。
-- 新增或修改账号时替换下方的哈希值即可。
-- ============================================================================

INSERT INTO fm_user (username, password_hash, display_name, status)
VALUES ('gyqnb', '$2b$12$CwChmSxOlIqNlbuinebs3ujwsaetBfLy96rlZnR1MfSr4vdkki4Du', 'gyqnb', 'ACTIVE');

INSERT INTO fm_user (username, password_hash, display_name, status)
VALUES ('admin', '$2b$12$fVYA.GavXjz.9m.qDK.SpO6YBXXEqCaCYBv2cDe3eyd.ti8Pch7Zq', 'admin', 'ACTIVE');

