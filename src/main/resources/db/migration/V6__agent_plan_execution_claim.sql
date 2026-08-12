-- Android 在真正修改本地文件前认领计划执行权。
-- client_execution_id 用于区分同一执行重试和另一个客户端的重复执行请求。
ALTER TABLE fm_agent_plan
    ADD COLUMN client_execution_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL
        COMMENT 'Android 本次执行认领 UUID；同一 UUID 可幂等重试'
        AFTER decided_at,
    ADD COLUMN execution_started_at DATETIME(3) NULL
        COMMENT '计划进入 EXECUTING 的服务端时间，UTC'
        AFTER client_execution_id,
    ADD UNIQUE KEY uk_fm_agent_plan_execution_id (client_execution_id);
