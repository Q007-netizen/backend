package com.filemate.server.support.agent;

import com.filemate.server.domain.dto.CleanupIntentDTO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.CleanupTimeBasis;
import com.filemate.server.exception.BusinessException;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/** 校验 CLEANUP 模型输出的筛选字段，阻止其携带可执行文件身份或位置。 */
@Component
public class CleanupIntentValidator {

    public static final int MAX_LIMIT = 50;

    private static final Pattern URI_PATTERN =
            Pattern.compile("(?i)\\b[a-z][a-z0-9+.-]*://");
    private static final Pattern WINDOWS_PATH_PATTERN =
            Pattern.compile("(?i)(^|\\s)[a-z]:[\\\\/]");
    private static final Pattern UNIX_PATH_PATTERN =
            Pattern.compile("(^|\\s)/[^\\s]+");
    private static final Pattern UNC_PATH_PATTERN =
            Pattern.compile("(^|\\s)\\\\\\\\[^\\s]+");
    private static final Pattern SQL_PATTERN = Pattern.compile(
            "(?is)\\b(select\\s+.+\\s+from|insert\\s+into|update\\s+.+\\s+set|"
                    + "delete\\s+from|drop\\s+(table|database)|alter\\s+table)\\b"
    );

    public void validate(CleanupIntentDTO intent) {
        if (intent == null) {
            throw invalid("清理建议筛选参数不能为空");
        }
        if (!"CLEANUP_SUGGESTION".equals(intent.getAction())) {
            throw invalid("CLEANUP action 必须为 CLEANUP_SUGGESTION");
        }
        if (Boolean.TRUE.equals(intent.getTargetFromPreviousList())) {
            if (intent.getDateFrom() != null || intent.getDateTo() != null
                    || intent.getMinimumSizeBytes() != null
                    || (intent.getFileType() != null && !intent.getFileType().isBlank())
                    || (intent.getDirectory() != null && !intent.getDirectory().isBlank())) {
                throw invalid("引用上一轮文件列表时不得同时提供新的筛选条件");
            }
            normalizeAndValidateLimit(intent);
            return;
        }
        if (intent.getTimeBasis() == null) {
            intent.setTimeBasis(CleanupTimeBasis.MODIFIED_AT);
        }
        if (intent.getDateFrom() != null && intent.getDateFrom() < 0) {
            throw invalid("dateFrom 必须为有效的毫秒时间戳");
        }
        if (intent.getDateTo() != null && intent.getDateTo() < 0) {
            throw invalid("dateTo 必须为有效的毫秒时间戳");
        }
        if (intent.getDateFrom() != null && intent.getDateTo() != null
                && intent.getDateFrom() > intent.getDateTo()) {
            throw invalid("dateFrom 不能晚于 dateTo");
        }
        normalizeAndValidateLimit(intent);
        if (intent.getMinimumSizeBytes() != null && intent.getMinimumSizeBytes() < 0) {
            throw invalid("minimumSizeBytes 不能小于 0");
        }
        validateText(intent.getFileType(), "fileType", 50);
        validateText(intent.getDirectory(), "directory", 200);
    }

    private void normalizeAndValidateLimit(CleanupIntentDTO intent) {
        if (intent.getLimit() == null) {
            intent.setLimit(30);
        }
        if (intent.getLimit() < 1 || intent.getLimit() > MAX_LIMIT) {
            throw invalid("CLEANUP limit 必须在 1 到 50 之间");
        }
    }

    private void validateText(String value, String field, int maxLength) {
        if (value == null || value.isBlank()) {
            return;
        }
        String normalized = value.trim();
        if (normalized.length() > maxLength) {
            throw invalid(field + " 长度不能超过 " + maxLength + " 个字符");
        }
        if (URI_PATTERN.matcher(normalized).find()
                || WINDOWS_PATH_PATTERN.matcher(normalized).find()
                || UNIX_PATH_PATTERN.matcher(normalized).find()
                || UNC_PATH_PATTERN.matcher(normalized).find()
                || SQL_PATTERN.matcher(normalized).find()) {
            throw new BusinessException(
                    ApiErrorCode.FILE_QUERY_PLAN_UNSUPPORTED,
                    "清理建议筛选不得包含 SQL、URI 或文件系统路径"
            );
        }
    }

    private BusinessException invalid(String message) {
        return new BusinessException(ApiErrorCode.FILE_QUERY_PLAN_INVALID, message);
    }
}
