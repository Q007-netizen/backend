package com.filemate.server.support.agent;

import com.filemate.server.domain.dto.DeleteFileIntentDTO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.OperationScope;
import com.filemate.server.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DeleteFileIntentParserTest {

    private final OperationIntentParser parser =
            new OperationIntentParser(new ObjectMapper());

    @Test
    void parsesPlainAndCodeFenceJson() {
        DeleteFileIntentDTO plain = parser.parse("""
                {
                  "action": "MOVE_TO_TRASH",
                  "scope": "ALL_MATCHES",
                  "keywords": ["周报"],
                  "dateFrom": null,
                  "dateTo": null,
                  "fileType": "pdf",
                  "directory": null,
                  "sizeMin": null,
                  "sizeMax": null
                }
                """, DeleteFileIntentDTO.class);
        assertEquals("MOVE_TO_TRASH", plain.getAction());
        assertEquals(OperationScope.ALL_MATCHES, plain.getScope());
        assertEquals("pdf", plain.getFileType());

        DeleteFileIntentDTO fenced = parser.parse("""
                ```json
                {"action":"MOVE_TO_TRASH","scope":"SINGLE","keywords":["临时"]}
                ```
                """, DeleteFileIntentDTO.class);
        assertEquals(OperationScope.SINGLE, fenced.getScope());
    }

    @Test
    void parsesTopMatchesSortAndLimit() {
        DeleteFileIntentDTO intent = parser.parse("""
                {
                  "action": "MOVE_TO_TRASH",
                  "scope": "TOP_MATCHES",
                  "keywords": [],
                  "fileType": "IMAGE",
                  "sortField": "MODIFIED_AT",
                  "sortDirection": "DESC",
                  "limit": 3
                }
                """, DeleteFileIntentDTO.class);

        assertEquals(OperationScope.TOP_MATCHES, intent.getScope());
        assertEquals(3, intent.getLimit());
        assertEquals(com.filemate.server.enums.FileQuerySortField.MODIFIED_AT,
                intent.getSortField());
        assertEquals(com.filemate.server.enums.FileQuerySortDirection.DESC,
                intent.getSortDirection());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "not-json",
            "{\"action\":\"DELETE\",\"scope\":\"UNKNOWN\"}",
            "{\"action\":\"MOVE_TO_TRASH\",\"fileUid\":\"x\"}",
            "{\"action\":\"MOVE_TO_TRASH\",\"path\":\"/secret\"}",
            "{\"action\":\"MOVE_TO_TRASH\"} {\"action\":\"MOVE_TO_TRASH\"}",
            "说明：{\"action\":\"MOVE_TO_TRASH\",\"scope\":\"SINGLE\"}",
            "{\"action\":\"MOVE_TO_TRASH\",\"scope\":\"SINGLE\"} done",
            "```text\n{\"action\":\"MOVE_TO_TRASH\",\"scope\":\"SINGLE\"}\n```"
    })
    void rejectsMalformedScopeIdentityPathAndTrailingJson(String rawOutput) {
        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> parser.parse(rawOutput, DeleteFileIntentDTO.class)
        );
        assertEquals(ApiErrorCode.AGENT_OUTPUT_INVALID, exception.getErrorCode());
    }
}
