package com.filemate.server.exception;

import com.filemate.server.enums.ApiErrorCode;

/**
 * 业务异常。
 * 所有业务逻辑中需要中断请求并返回错误时抛出此类。
 * 由 GlobalExceptionHandler 统一捕获并转换为 ApiEnvelope 响应。
 */
public class BusinessException extends RuntimeException {

    private final ApiErrorCode errorCode;

    public BusinessException(ApiErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
    }

    public BusinessException(ApiErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ApiErrorCode getErrorCode() { return errorCode; }
}
