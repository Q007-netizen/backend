package com.filemate.server.support.agent;

import com.filemate.server.enums.AgentTypeEnum;
import com.filemate.server.exception.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AgentRouteResultParserTest {

    private final AgentRouteResultParser parser = new AgentRouteResultParser();

    @Test
    void acceptsExactEnumAndTransportWhitespace() {
        assertEquals(AgentTypeEnum.FIND, parser.parse("  FIND\n"));
        assertEquals(AgentTypeEnum.CHAT, parser.parse("CHAT"));
        assertEquals(AgentTypeEnum.ACTIVITY, parser.parse("ACTIVITY"));
        assertEquals(AgentTypeEnum.FAVORITE, parser.parse("FAVORITE"));
        assertEquals(AgentTypeEnum.CATEGORY, parser.parse("CATEGORY"));
    }

    @Test
    void rejectsDecoratedUnknownAndSelfRoutingOutputs() {
        assertThrows(BusinessException.class, () -> parser.parse("FIND，因为用户要找文件"));
        assertThrows(BusinessException.class, () -> parser.parse("```FIND```"));
        assertThrows(BusinessException.class, () -> parser.parse("find"));
        assertThrows(BusinessException.class, () -> parser.parse("UNKNOWN"));
        assertThrows(BusinessException.class, () -> parser.parse("ROUTE"));
    }
}
