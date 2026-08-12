package com.filemate.server.support.agent;

import com.filemate.server.domain.dto.ActivityQueryPlanModelDTO;
import com.filemate.server.domain.dto.FileQueryPlanRequestDTO;
import com.filemate.server.domain.vo.ActivityQueryPlanVO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.FileQuerySortDirection;
import com.filemate.server.exception.BusinessException;
import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

@Component
public class ActivityQueryPlanValidator {

    public void validateRequest(FileQueryPlanRequestDTO request) {
        try {
            ZoneId.of(request.getTimezone());
            OffsetDateTime.parse(request.getClientNow());
        } catch (DateTimeException exception) {
            throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, "Invalid timezone or clientNow");
        }
        if (Locale.forLanguageTag(request.getLocale()).getLanguage().isBlank()) {
            throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, "Invalid locale");
        }
    }

    public ActivityQueryPlanVO validateAndNormalize(
            String activityQueryPlanId,
            ActivityQueryPlanModelDTO model
    ) {
        if (model == null) {
            throw invalid("活动查询计划为空");
        }
        if (model.getOccurredAfterMillis() != null
                && model.getOccurredBeforeMillis() != null
                && model.getOccurredAfterMillis() > model.getOccurredBeforeMillis()) {
            throw invalid("活动开始时间不能晚于结束时间");
        }
        if (model.getLimit() == null || model.getLimit() < 1 || model.getLimit() > 30) {
            throw invalid("limit 必须在 1 到 30 之间");
        }
        if (model.getConfidence() == null
                || !Double.isFinite(model.getConfidence())
                || model.getConfidence() < 0
                || model.getConfidence() > 1) {
            throw invalid("confidence 必须在 0 到 1 之间");
        }
        rejectNullItems(model.getActions(), "actions");
        rejectNullItems(model.getSources(), "sources");
        rejectNullItems(model.getCategories(), "categories");

        List<String> keywords = normalizeKeywords(model.getKeywords());
        return ActivityQueryPlanVO.builder()
                .activityQueryPlanId(activityQueryPlanId)
                .keywords(keywords)
                .actions(model.getActions() == null
                        ? Collections.emptyList()
                        : List.copyOf(new LinkedHashSet<>(model.getActions())))
                .sources(model.getSources() == null
                        ? Collections.emptyList()
                        : List.copyOf(new LinkedHashSet<>(model.getSources())))
                .categories(model.getCategories() == null
                        ? Collections.emptyList()
                        : List.copyOf(new LinkedHashSet<>(model.getCategories())))
                .occurredAfterMillis(model.getOccurredAfterMillis())
                .occurredBeforeMillis(model.getOccurredBeforeMillis())
                .sortDirection(model.getSortDirection() == null
                        ? FileQuerySortDirection.DESC
                        : model.getSortDirection())
                .limit(model.getLimit())
                .confidence(model.getConfidence())
                .build();
    }

    private List<String> normalizeKeywords(List<String> input) {
        if (input == null || input.isEmpty()) {
            return Collections.emptyList();
        }
        if (input.size() > 8) {
            throw invalid("keywords 最多 8 个");
        }
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String item : input) {
            if (item == null || item.trim().isEmpty() || item.trim().length() > 100) {
                throw invalid("keyword 不能为空且最多 100 个字符");
            }
            result.add(item.trim());
        }
        return List.copyOf(result);
    }

    private void rejectNullItems(List<?> values, String fieldName) {
        if (values != null && values.stream().anyMatch(item -> item == null)) {
            throw invalid(fieldName + " 不能包含空值");
        }
    }

    private BusinessException invalid(String message) {
        return new BusinessException(ApiErrorCode.AI_QUERY_PLANNER_OUTPUT_INVALID, message);
    }
}
