package com.filemate.server.service;

import com.filemate.server.domain.dto.FileQueryPlanModelDTO;
import com.filemate.server.domain.dto.FileQueryPlanRequestDTO;
import com.filemate.server.domain.vo.FileQueryPlanVO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.FileQueryCategory;
import com.filemate.server.enums.FileQueryIntent;
import com.filemate.server.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FileQueryPlanValidatorTest {

    private final FileQueryPlanValidator validator = new FileQueryPlanValidator();

    @Test
    void validatesRequestAndNormalizesAndroidLimit() {
        FileQueryPlanRequestDTO request = request();
        validator.validateRequest(request);
        FileQueryPlanModelDTO model = validModel();
        model.setLimit(50);
        model.setKeywords(List.of("报告", "报告"));
        model.setCategories(List.of(FileQueryCategory.PDF, FileQueryCategory.PDF));

        FileQueryPlanVO result = validator.validateAndNormalize("plan-id", model);

        assertEquals(30, result.getLimit());
        assertEquals(List.of("报告"), result.getKeywords());
        assertEquals(List.of(FileQueryCategory.PDF), result.getCategories());
    }

    @Test
    void rejectsReverseRange() {
        FileQueryPlanModelDTO reverseRange = validModel();
        reverseRange.setMinimumSizeBytes(200L);
        reverseRange.setMaximumSizeBytes(100L);
        BusinessException rangeError = assertThrows(
                BusinessException.class,
                () -> validator.validateAndNormalize("plan-id", reverseRange)
        );
        assertEquals(ApiErrorCode.AI_QUERY_PLANNER_OUTPUT_INVALID, rangeError.getErrorCode());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "content://media/external/images",
            "SELECT name FROM local_files",
            "C:\\Users\\D\\secret.txt",
            "/storage/emulated/0/Download/report.pdf"
    })
    void rejectsSqlUriAndFileSystemPaths(String unsafeKeyword) {
        FileQueryPlanModelDTO unsafe = validModel();
        unsafe.setKeywords(List.of(unsafeKeyword));
        BusinessException unsafeError = assertThrows(
                BusinessException.class,
                () -> validator.validateAndNormalize("plan-id", unsafe)
        );
        assertEquals(ApiErrorCode.FILE_QUERY_PLAN_UNSUPPORTED, unsafeError.getErrorCode());
    }

    @Test
    void rejectsInvalidTimezone() {
        FileQueryPlanRequestDTO request = request();
        request.setTimezone("Mars/Olympus");

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> validator.validateRequest(request)
        );

        assertEquals(ApiErrorCode.FILE_QUERY_PLAN_INVALID, exception.getErrorCode());
    }

    private static FileQueryPlanRequestDTO request() {
        FileQueryPlanRequestDTO request = new FileQueryPlanRequestDTO();
        request.setClientRequestId("6cf28f75-5a3c-4dd8-8e75-d847a8756d4d");
        request.setContent("最近五张图片");
        request.setLocale("zh-CN");
        request.setTimezone("Asia/Shanghai");
        request.setClientNow("2026-07-28T16:10:00+08:00");
        return request;
    }

    private static FileQueryPlanModelDTO validModel() {
        FileQueryPlanModelDTO model = new FileQueryPlanModelDTO();
        model.setIntent(FileQueryIntent.SEARCH);
        model.setCategories(List.of(FileQueryCategory.IMAGE));
        model.setFavoriteOnly(false);
        model.setLimit(5);
        model.setConfidence(0.98);
        return model;
    }
}
