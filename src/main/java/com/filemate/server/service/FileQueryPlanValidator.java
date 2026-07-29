package com.filemate.server.service;

import com.filemate.server.domain.dto.FileQueryPlanModelDTO;
import com.filemate.server.domain.dto.FileQueryPlanRequestDTO;
import com.filemate.server.domain.vo.FileQueryPlanVO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.FileQueryCategory;
import com.filemate.server.enums.FileQuerySortDirection;
import com.filemate.server.enums.FileQuerySortField;
import com.filemate.server.exception.BusinessException;
import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 第一阶段查询计划的最终安全边界。模型输出只有通过这里后才能发送给 Android。
 */
@Component
public class FileQueryPlanValidator {

    private static final int MAX_ANDROID_CANDIDATES = 30;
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

    /**
     * 校验不能完全由 Bean Validation 表达的时区、时间和语言字段。
     */
    public void validateRequest(FileQueryPlanRequestDTO request) {
        try {
            ZoneId.of(request.getTimezone());
            OffsetDateTime.parse(request.getClientNow());
        } catch (DateTimeException exception) {
            throw invalid("timezone 或 clientNow 格式不合法");
        }

        Locale locale = Locale.forLanguageTag(request.getLocale());
        if (locale.getLanguage().isBlank()) {
            throw invalid("locale 格式不合法");
        }
    }

    /**
     * 严格校验并归一化模型结果，返回不可被模型继续修改的响应对象。
     */
    public FileQueryPlanVO validateAndNormalize(
            String queryPlanId,
            FileQueryPlanModelDTO model
    ) {
        if (model == null || model.getIntent() == null) {
            throw outputInvalid("缺少 intent");
        }

        List<String> keywords = normalizeKeywords(model.getKeywords());
        List<FileQueryCategory> categories = normalizeCategories(model.getCategories());
        validateRange(
                model.getModifiedAfterMillis(),
                model.getModifiedBeforeMillis(),
                "修改时间"
        );
        validateSizeRange(model.getMinimumSizeBytes(), model.getMaximumSizeBytes());

        if (model.getLimit() == null || model.getLimit() < 1 || model.getLimit() > 50) {
            throw outputInvalid("limit 必须在 1 到 50 之间");
        }
        if (model.getConfidence() == null
                || !Double.isFinite(model.getConfidence())
                || model.getConfidence() < 0
                || model.getConfidence() > 1) {
            throw outputInvalid("confidence 必须在 0 到 1 之间");
        }

        return FileQueryPlanVO.builder()
                .queryPlanId(queryPlanId)
                .intent(model.getIntent())
                .keywords(keywords)
                .categories(categories)
                .source(model.getSource())
                .modifiedAfterMillis(model.getModifiedAfterMillis())
                .modifiedBeforeMillis(model.getModifiedBeforeMillis())
                .minimumSizeBytes(model.getMinimumSizeBytes())
                .maximumSizeBytes(model.getMaximumSizeBytes())
                .favoriteOnly(Boolean.TRUE.equals(model.getFavoriteOnly()))
                .sortField(model.getSortField() == null
                        ? FileQuerySortField.MODIFIED_AT : model.getSortField())
                .sortDirection(model.getSortDirection() == null
                        ? FileQuerySortDirection.DESC : model.getSortDirection())
                // Android 第二阶段最多接收 30 个候选文件，因此计划上限也在此收紧。
                .limit(Math.min(model.getLimit(), MAX_ANDROID_CANDIDATES))
                .confidence(model.getConfidence())
                .build();
    }

    private List<String> normalizeKeywords(List<String> rawKeywords) {
        if (rawKeywords == null || rawKeywords.isEmpty()) {
            return Collections.emptyList();
        }
        if (rawKeywords.size() > 8) {
            throw outputInvalid("keywords 最多 8 个");
        }

        Set<String> unique = new LinkedHashSet<>();
        for (String rawKeyword : rawKeywords) {
            if (rawKeyword == null || rawKeyword.trim().isEmpty()) {
                throw outputInvalid("keyword 不能为空");
            }
            String keyword = rawKeyword.trim();
            if (keyword.length() > 100) {
                throw outputInvalid("单个 keyword 不能超过 100 个字符");
            }
            rejectExecutableLocation(keyword);
            unique.add(keyword);
        }
        return List.copyOf(unique);
    }

    private List<FileQueryCategory> normalizeCategories(List<FileQueryCategory> rawCategories) {
        if (rawCategories == null || rawCategories.isEmpty()) {
            return Collections.emptyList();
        }
        if (rawCategories.stream().anyMatch(item -> item == null)) {
            throw outputInvalid("categories 不能包含空值");
        }
        return List.copyOf(new LinkedHashSet<>(rawCategories));
    }

    private void validateRange(Long lower, Long upper, String fieldName) {
        if (lower != null && upper != null && lower > upper) {
            throw outputInvalid(fieldName + "下限不能大于上限");
        }
    }

    private void validateSizeRange(Long lower, Long upper) {
        if ((lower != null && lower < 0) || (upper != null && upper < 0)) {
            throw outputInvalid("文件大小不能为负数");
        }
        validateRange(lower, upper, "文件大小");
    }

    private void rejectExecutableLocation(String value) {
        if (URI_PATTERN.matcher(value).find()
                || WINDOWS_PATH_PATTERN.matcher(value).find()
                || UNIX_PATH_PATTERN.matcher(value).find()
                || SQL_PATTERN.matcher(value).find()) {
            throw new BusinessException(
                    ApiErrorCode.FILE_QUERY_PLAN_UNSUPPORTED,
                    "查询计划不得包含 SQL、URI 或文件系统路径"
            );
        }
    }

    private BusinessException invalid(String message) {
        return new BusinessException(ApiErrorCode.FILE_QUERY_PLAN_INVALID, message);
    }

    private BusinessException outputInvalid(String message) {
        return new BusinessException(ApiErrorCode.AI_QUERY_PLANNER_OUTPUT_INVALID, message);
    }
}
