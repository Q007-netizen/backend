package com.filemate.server.support.agent;

import com.filemate.server.domain.dto.FileSearchParams;
import com.filemate.server.domain.dto.OperationIntentDTO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.OperationScope;
import com.filemate.server.exception.BusinessException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

/** Validates the model-controlled portion of a trusted cloud-index search. */
@Component
public class FileSearchIntentValidator {

    public static final int MAX_FIND_LIMIT = 50;
    public static final int MAX_OPERATION_LIMIT = 30;

    private static final Pattern URI_PATTERN =
            Pattern.compile("(?i)\\b[a-z][a-z0-9+.-]*://");
    private static final Pattern WINDOWS_PATH_PATTERN =
            Pattern.compile("(?i)(^|\\s)[a-z]:[\\\\/]");
    private static final Pattern UNIX_PATH_PATTERN =
            Pattern.compile("(^|\\s)/(?:[^\\s/]+/)+");
    private static final Pattern SQL_PATTERN = Pattern.compile(
            "(?is)\\b(select\\s+.+\\s+from|insert\\s+into|update\\s+.+\\s+set|"
                    + "delete\\s+from|drop\\s+(table|database)|alter\\s+table)\\b"
    );

    public void validateFind(FileSearchParams params) {
        validateCommon(params);
        Integer limit = params.getLimit();
        if (limit != null && (limit < 1 || limit > MAX_FIND_LIMIT)) {
            throw invalid("FIND limit 必须在 1 到 50 之间");
        }
    }

    public void validateOperation(OperationIntentDTO intent, boolean multipleAllowed) {
        validateCommon(intent);
        // ════════════════════════════════════════════════════════════════
        // 【新增 2026-08-06】上一轮列表引用分支
        // targetItemIndex 指向上一轮 SEARCH_RESULT 列表中的单个文件；
        // targetFromPreviousList 指向整批文件。两者都由服务端按可信 UID
        // 二次解析（resolveSelected），不经过全新搜索，因此无需校验
        // scope/limit 等全新搜索条件。仍保留 validateCommon 拦截 SQL/URI/路径。
        // ════════════════════════════════════════════════════════════════
        if (intent.getTargetItemIndex() != null
                || Boolean.TRUE.equals(intent.getTargetFromPreviousList())) {
            return;
        }
        OperationScope scope = intent.getScope();
        Integer limit = intent.getLimit();
        if (scope == null) {
            throw invalid("scope 不能为空");
        }
        switch (scope) {
            case SINGLE -> {
                if (limit != null && limit != 1) {
                    throw invalid("SINGLE 只允许 limit 为空或 1");
                }
            }
            case TOP_MATCHES -> {
                if (!multipleAllowed) {
                    throw invalid("当前操作不支持 TOP_MATCHES");
                }
                if (limit == null || limit < 1 || limit > MAX_OPERATION_LIMIT) {
                    throw invalid("TOP_MATCHES limit 必须在 1 到 30 之间");
                }
            }
            case ALL_MATCHES -> {
                if (limit != null) {
                    throw invalid("ALL_MATCHES 不允许设置 limit");
                }
            }
        }
    }

    private void validateCommon(FileSearchParams params) {
        if (params == null) {
            throw invalid("文件筛选参数不能为空");
        }
        List<String> keywords = params.getKeywords();
        if (keywords != null) {
            if (keywords.size() > 8) {
                throw invalid("keywords 最多 8 个");
            }
            for (String keyword : keywords) {
                if (keyword == null || keyword.isBlank() || keyword.trim().length() > 100) {
                    throw invalid("keyword 必须为 1 到 100 个字符");
                }
                rejectExecutableLocation(keyword.trim());
            }
        }
        rejectExecutableLocation(params.getDirectory());
        rejectExecutableLocation(params.getFileType());
    }

    private void rejectExecutableLocation(String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (URI_PATTERN.matcher(value).find()
                || WINDOWS_PATH_PATTERN.matcher(value).find()
                || UNIX_PATH_PATTERN.matcher(value).find()
                || SQL_PATTERN.matcher(value).find()) {
            throw new BusinessException(
                    ApiErrorCode.FILE_QUERY_PLAN_UNSUPPORTED,
                    "文件筛选不得包含 SQL、URI 或文件系统路径"
            );
        }
    }

    private BusinessException invalid(String message) {
        return new BusinessException(ApiErrorCode.FILE_QUERY_PLAN_INVALID, message);
    }
}
