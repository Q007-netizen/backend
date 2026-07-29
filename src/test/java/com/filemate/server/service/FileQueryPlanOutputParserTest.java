package com.filemate.server.service;

import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.FileQueryIntent;
import com.filemate.server.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FileQueryPlanOutputParserTest {

    private final FileQueryPlanOutputParser parser =
            new FileQueryPlanOutputParser(new ObjectMapper());

    @Test
    void parsesStrictValidJson() {
        String json = """
                {
                  "intent": "SEARCH",
                  "keywords": [],
                  "categories": ["IMAGE"],
                  "source": null,
                  "modifiedAfterMillis": null,
                  "modifiedBeforeMillis": null,
                  "minimumSizeBytes": null,
                  "maximumSizeBytes": null,
                  "favoriteOnly": false,
                  "sortField": "MODIFIED_AT",
                  "sortDirection": "DESC",
                  "limit": 5,
                  "confidence": 0.98
                }
                """;

        assertEquals(FileQueryIntent.SEARCH, parser.parse(json).getIntent());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "not-json",
            "{\"intent\":\"UNKNOWN\"}",
            "{\"intent\":\"SEARCH\",\"unexpected\":true}",
            "{\"intent\":\"SEARCH\"} {\"intent\":\"SEARCH\"}",
            "```json"
    })
    void rejectsMalformedUnknownOrTrailingOutput(String rawOutput) {
        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> parser.parse(rawOutput)
        );

        assertEquals(ApiErrorCode.AI_QUERY_PLANNER_OUTPUT_INVALID, exception.getErrorCode());
    }
}
