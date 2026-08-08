package com.filemate.server.enums;

/**
 * API 错误码枚举。
 * 每个错误码对应一个 HTTP 状态码和一个人类可读的描述。
 */
public enum ApiErrorCode {

    // 通用
    VALIDATION_ERROR(400, "请求字段不合法"),
    RATE_LIMITED(429, "请求过于频繁，请稍后重试"),
    INTERNAL_ERROR(500, "服务器内部错误"),

    // 鉴权
    AUTH_REQUIRED(401, "请先登录或创建访客身份"),
    LOGIN_FAILED(401, "账号或密码错误"),
    REFRESH_TOKEN_INVALID(401, "Refresh Token 无效或已过期"),
    REFRESH_TOKEN_REPLAY(401, "检测到 Refresh Token 重放"),
    ACCESS_DENIED(403, "无权访问该资源"),
    ACCOUNT_LOCKED(423, "账号已被临时锁定，请稍后重试"),

    // 对话
    CONVERSATION_NOT_FOUND(404, "对话不存在或无权访问"),
    MESSAGE_NOT_FOUND(404, "消息不存在"),

    // 附件
    ATTACHMENT_NOT_FOUND(404, "附件不存在"),
    ATTACHMENT_EMPTY(400, "不能上传空文件"),
    ATTACHMENT_INVALID_FILENAME(400, "文件名不合法"),
    ATTACHMENT_TOO_LARGE(413, "附件超过大小限制"),
    ATTACHMENT_TYPE_MISMATCH(415, "文件内容与扩展名不一致"),
    ATTACHMENT_TYPE_UNSUPPORTED(415, "不支持的文件格式"),
    ATTACHMENT_PARSE_FAILED(422, "文件解析失败"),
    ATTACHMENT_NOT_READY(409, "附件仍在解析中"),

    // AI
    AI_KEY_REQUIRED(400, "访客必须提供 DeepSeek API Key"),
    AI_KEY_INVALID(401, "DeepSeek API Key 无效"),
    AI_PROVIDER_ERROR(502, "AI 服务返回异常"),
    AI_PROVIDER_TIMEOUT(504, "AI 服务响应超时"),
    AI_PROVIDER_RATE_LIMITED(429, "AI 服务限流"),

    // Agent
    AGENT_OUTPUT_INVALID(500, "Agent 返回的结果不符合规范"),
    AGENT_NOT_SUPPORTED(422, "当前智能体能力尚未开放"),
    FILE_QUERY_PLAN_INVALID(400, "文件查询计划不合法"),
    FILE_QUERY_PLAN_UNSUPPORTED(422, "文件查询计划包含不支持的条件"),
    FILE_QUERY_PLAN_EXPIRED(410, "文件查询计划已过期"),
    FILE_QUERY_PLAN_NOT_OWNED(403, "无权使用该文件查询计划"),
    AI_QUERY_PLANNER_TIMEOUT(504, "文件查询计划生成超时"),
    AI_QUERY_PLANNER_OUTPUT_INVALID(502, "AI 返回的文件查询计划不符合规范"),
    PLAN_NOT_FOUND(404, "操作计划不存在"),
    PLAN_EXPIRED(410, "操作计划已过期"),
    PLAN_ALREADY_DECIDED(409, "该计划已经提交过决定"),
    PLAN_EXECUTION_CLAIMED(409, "操作计划已由其他执行会话启动"),

    // 云端文件索引同步
    CLOUD_SYNC_ACCOUNT_REQUIRED(403, "云端文件索引目前仅对固定账号开放"),
    DEVICE_NOT_FOUND(404, "同步设备不存在或无权访问"),
    DEVICE_REVOKED(403, "同步设备已被撤销"),
    SYNC_GENERATION_MISMATCH(409, "本地索引代次与服务端不一致"),
    SYNC_BASELINE_NOT_STARTED(409, "文件索引基线尚未开始"),
    SYNC_BASELINE_INCOMPLETE(409, "文件索引基线数量或摘要不完整"),
    SYNC_BATCH_CONFLICT(409, "同一同步批次的内容不一致"),
    SYNC_FILE_CONFLICT(409, "同一文件版本的元数据不一致"),
    SYNC_BASELINE_REQUIRED(409, "请先完成文件索引基线同步"),
    SYNC_SEQUENCE_GAP(409, "客户端同步序号不连续"),
    SYNC_CHANGE_CONFLICT(409, "同步变更与已接收记录冲突"),

    // 幂等
    DUPLICATE_CLIENT_MESSAGE(409, "重复的消息请求");

    private final int httpStatus;
    private final String message;

    ApiErrorCode(int httpStatus, String message) {
        this.httpStatus = httpStatus;
        this.message = message;
    }

    public int getHttpStatus() { return httpStatus; }
    public String getMessage() { return message; }
}
