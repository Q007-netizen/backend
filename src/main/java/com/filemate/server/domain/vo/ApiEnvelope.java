package com.filemate.server.domain.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.filemate.server.enums.ApiErrorCode;

import java.time.Instant;

/**
 * 统一 API 响应包装。
 * 所有 Controller 返回值必须通过此类包装。
 *
 * @param <T> 业务数据类型
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ApiEnvelope<T> {

    private final String code;
    private final String message;
    private final T data;
    private final String requestId;
    private final Instant timestamp;

    private ApiEnvelope(String code, String message, T data, String requestId) {
        this.code = code;
        this.message = message;
        this.data = data;
        this.requestId = requestId;
        this.timestamp = Instant.now();
    }

    /**
     * 成功响应。
     */
    public static <T> ApiEnvelope<T> success(T data, String requestId) {
        return new ApiEnvelope<>("OK", "success", data, requestId);
    }

    /**
     * 成功响应（无 data 时使用）。
     */
    public static ApiEnvelope<Void> success(String requestId) {
        return new ApiEnvelope<>("OK", "success", null, requestId);
    }

    /**
     * 失败响应。
     */
    public static <T> ApiEnvelope<T> error(ApiErrorCode errorCode, String requestId) {
        return new ApiEnvelope<>(errorCode.name(), errorCode.getMessage(), null, requestId);
    }

    /**
     * 带详细信息的失败响应。
     */
    public static <T> ApiEnvelope<T> error(ApiErrorCode errorCode, String message, String requestId) {
        return new ApiEnvelope<>(errorCode.name(), message, null, requestId);
    }

    // ---- Getters ----

    public String getCode() { return code; }
    public String getMessage() { return message; }
    public T getData() { return data; }
    public String getRequestId() { return requestId; }
    public Instant getTimestamp() { return timestamp; }
}
