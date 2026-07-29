package com.filemate.server.handler;

import com.filemate.server.domain.vo.ApiEnvelope;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.utils.RequestContext;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * 全局异常处理。
 * 将各类异常统一转换为 ApiEnvelope 格式的 HTTP 响应。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * 业务异常。
     */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiEnvelope<Void>> handleBusiness(BusinessException ex,
                                                             HttpServletRequest request) {
        var code = ex.getErrorCode();
        log.warn("Business error: code={}, message={}, requestId={}",
                code.name(), ex.getMessage(), RequestContext.getRequestId());
        return ResponseEntity
                .status(code.getHttpStatus())
                .body(ApiEnvelope.error(code, ex.getMessage(), RequestContext.getRequestId()));
    }

    /**
     * Multipart 大小限制在进入 Controller 前生效，也必须返回统一附件错误码。
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiEnvelope<Void>> handleMaxUploadSize(
            MaxUploadSizeExceededException ex
    ) {
        log.warn("Attachment upload too large: requestId={}", RequestContext.getRequestId());
        return ResponseEntity
                .status(ApiErrorCode.ATTACHMENT_TOO_LARGE.getHttpStatus())
                .body(ApiEnvelope.error(
                        ApiErrorCode.ATTACHMENT_TOO_LARGE,
                        RequestContext.getRequestId()
                ));
    }

    /**
     * 参数校验失败（@Valid / @Validated）。
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiEnvelope<Void>> handleValidation(MethodArgumentNotValidException ex,
                                                               HttpServletRequest request) {
        FieldError fieldError = ex.getBindingResult().getFieldError();
        String detail = fieldError != null
                ? fieldError.getField() + ": " + fieldError.getDefaultMessage()
                : "请求参数不合法";
        log.warn("Validation error: {}, requestId={}", detail, RequestContext.getRequestId());
        return ResponseEntity
                .badRequest()
                .body(ApiEnvelope.error(ApiErrorCode.VALIDATION_ERROR, detail, RequestContext.getRequestId()));
    }

    /**
     * 兜底：未预期的异常。
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiEnvelope<Void>> handleUnknown(Exception ex,
                                                            HttpServletRequest request) {
        log.error("Unexpected error: requestId={}", RequestContext.getRequestId(), ex);
        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiEnvelope.error(ApiErrorCode.INTERNAL_ERROR, RequestContext.getRequestId()));
    }
}
