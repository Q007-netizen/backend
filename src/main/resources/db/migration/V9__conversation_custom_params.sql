-- ============================================================================
-- FileMate 会话自定义参数
-- 数据库版本：V9
-- 目标数据库：MySQL 8.0.36+
-- 字符集：utf8mb4
--
-- 说明：
-- 1. agent_identity（语气数字编码）已存在于 fm_conversation 表中，
--    本脚本只补齐实体新增的 custom_params 列，不重复添加 agent_identity。
-- 2. custom_params 用于存储会话级自定义参数，如自定义语气指令文本。
-- ============================================================================

SET NAMES utf8mb4;

ALTER TABLE fm_conversation
    ADD COLUMN custom_params VARCHAR(500) NULL
        COMMENT '会话自定义参数（如自定义语气指令文本）'
        AFTER agent_identity;
