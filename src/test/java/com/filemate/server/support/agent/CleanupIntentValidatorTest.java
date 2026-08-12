package com.filemate.server.support.agent;

import com.filemate.server.domain.dto.CleanupIntentDTO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.CleanupTimeBasis;
import com.filemate.server.exception.BusinessException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CleanupIntentValidatorTest {

    private final OperationIntentParser parser = new OperationIntentParser(new ObjectMapper());
    private final CleanupIntentValidator validator = new CleanupIntentValidator();

    @Test
    void missingOptionalValuesUseSafeDefaults() {
        CleanupIntentDTO intent = parser.parse(
                "{\"action\":\"CLEANUP_SUGGESTION\"}", CleanupIntentDTO.class);

        validator.validate(intent);

        assertEquals(30, intent.getLimit());
        assertEquals(CleanupTimeBasis.MODIFIED_AT, intent.getTimeBasis());
    }

    @Test
    void unknownFileIdentityIsRejectedDuringStrictDeserialization() {
        BusinessException exception = assertThrows(BusinessException.class, () -> parser.parse(
                "{\"action\":\"CLEANUP_SUGGESTION\",\"fileUid\":\"uid\"}",
                CleanupIntentDTO.class));

        assertEquals(ApiErrorCode.AGENT_OUTPUT_INVALID, exception.getErrorCode());
    }

    @Test
    void mutationActionIsRejectedByValidator() {
        CleanupIntentDTO intent = parser.parse(
                "{\"action\":\"MOVE_TO_TRASH\"}", CleanupIntentDTO.class);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> validator.validate(intent));

        assertEquals(ApiErrorCode.FILE_QUERY_PLAN_INVALID, exception.getErrorCode());
    }

    @Test
    void uriAndPathFiltersAreRejected() {
        CleanupIntentDTO intent = parser.parse(
                "{\"action\":\"CLEANUP_SUGGESTION\",\"directory\":\"content://files\"}",
                CleanupIntentDTO.class);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> validator.validate(intent));

        assertEquals(ApiErrorCode.FILE_QUERY_PLAN_UNSUPPORTED, exception.getErrorCode());
    }
}
