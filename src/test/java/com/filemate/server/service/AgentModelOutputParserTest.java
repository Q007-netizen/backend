package com.filemate.server.service;

import com.filemate.server.domain.dto.AgentModelOutputDTO;
import com.filemate.server.enums.AgentAction;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AgentModelOutputParserTest {

    private final AgentModelOutputParser parser =
            new AgentModelOutputParser(new ObjectMapper());

    @Test
    void parsesStrictPlanJson() {
        AgentModelOutputDTO result = parser.parse("""
                {
                  "answer": "找到目标文件",
                  "plan": {
                    "action": "MOVE_TO_TRASH",
                    "summary": "移入回收站",
                    "reason": "用户要求删除",
                    "affectedFileIds": [101],
                    "parameters": {},
                    "requiresConfirmation": true
                  }
                }
                """, "ANSWER_AND_PLAN");

        assertEquals("找到目标文件", result.getAnswer());
        assertEquals(AgentAction.MOVE_TO_TRASH, result.getPlan().getAction());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"answer\":\"x\",\"plan\":{\"action\":\"DELETE\"}}",
            "{\"answer\":\"x\",\"unknown\":true}",
            "{\"answer\":\"x\"} {\"answer\":\"y\"}",
            "{\"answer\":"
    })
    void rejectsUnknownActionFieldsTrailingOrMalformedJson(String rawOutput) {
        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> parser.parse(rawOutput, "ANSWER_AND_PLAN")
        );

        assertEquals(ApiErrorCode.AGENT_OUTPUT_INVALID, exception.getErrorCode());
    }

    @Test
    void answerOnlyFallsBackOnlyForPlainText() {
        AgentModelOutputDTO result = parser.parse("这是普通文本回答", "ANSWER_ONLY");
        assertEquals("这是普通文本回答", result.getAnswer());
        assertNull(result.getPlan());

        assertThrows(
                BusinessException.class,
                () -> parser.parse("{\"answer\":", "ANSWER_ONLY")
        );
    }
}
