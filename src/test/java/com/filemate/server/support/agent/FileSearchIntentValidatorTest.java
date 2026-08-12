package com.filemate.server.support.agent;

import com.filemate.server.domain.dto.FileSearchParams;
import com.filemate.server.domain.dto.MoveIntentDTO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.OperationScope;
import com.filemate.server.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FileSearchIntentValidatorTest {

    private final FileSearchIntentValidator validator = new FileSearchIntentValidator();

    @Test
    void acceptsFindLimitAndRejectsOutOfRangeOrExecutableLocations() {
        FileSearchParams valid = new FileSearchParams();
        valid.setKeywords(List.of("简历"));
        valid.setLimit(3);
        validator.validateFind(valid);

        valid.setLimit(51);
        assertCode(ApiErrorCode.FILE_QUERY_PLAN_INVALID, () -> validator.validateFind(valid));

        valid.setLimit(3);
        valid.setDirectory("content://downloads/tree");
        assertCode(ApiErrorCode.FILE_QUERY_PLAN_UNSUPPORTED, () -> validator.validateFind(valid));
    }

    @Test
    void enforcesSingleTopMatchesAndAllMatchesContracts() {
        MoveIntentDTO intent = new MoveIntentDTO();
        intent.setScope(OperationScope.SINGLE);
        intent.setLimit(1);
        validator.validateOperation(intent, true);

        intent.setLimit(2);
        assertInvalid(() -> validator.validateOperation(intent, true));

        intent.setScope(OperationScope.TOP_MATCHES);
        intent.setLimit(3);
        validator.validateOperation(intent, true);
        assertInvalid(() -> validator.validateOperation(intent, false));

        intent.setLimit(null);
        assertInvalid(() -> validator.validateOperation(intent, true));

        intent.setScope(OperationScope.ALL_MATCHES);
        validator.validateOperation(intent, true);
        intent.setLimit(3);
        assertInvalid(() -> validator.validateOperation(intent, true));
    }

    @Test
    void previousListReferencesBypassFreshSearchScopeValidation() {
        MoveIntentDTO byIndex = new MoveIntentDTO();
        byIndex.setScope(OperationScope.SINGLE);
        byIndex.setLimit(2); // 本应非法，但序号引用跳过全新搜索校验
        byIndex.setTargetItemIndex(3);
        validator.validateOperation(byIndex, true);

        MoveIntentDTO byBatch = new MoveIntentDTO();
        byBatch.setScope(OperationScope.SINGLE);
        byBatch.setLimit(2); // 本应非法，但整批引用跳过全新搜索校验
        byBatch.setTargetFromPreviousList(true);
        validator.validateOperation(byBatch, true);
    }

    private void assertInvalid(Runnable action) {
        assertCode(ApiErrorCode.FILE_QUERY_PLAN_INVALID, action);
    }

    private void assertCode(ApiErrorCode code, Runnable action) {
        BusinessException exception = assertThrows(BusinessException.class, action::run);
        assertEquals(code, exception.getErrorCode());
    }
}
