package com.filemate.server.support.agent;

import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.enums.AgentTypeEnum;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AgentChatReplayServiceRouteTest {

    @Test
    void cleanupSuggestionWithDeleteWordingReplaysAsCleanup() {
        AgentChatRequestDTO request = AgentChatRequestDTO.builder()
                .question("帮我查看最近两天的文件，有没有应该删除的")
                .build();

        AgentTypeEnum route = AgentChatReplayService.inferRoute(
                request,
                null,
                false,
                "我找到 2 个可以进一步检查的文件。\n这些只是清理建议，我不会直接删除。"
        );

        assertEquals(AgentTypeEnum.CLEANUP, route);
    }

    @Test
    void cleanupAnswerWithoutFilesStillReplaysAsCleanup() {
        AgentChatRequestDTO request = AgentChatRequestDTO.builder()
                .question("看看最近下载的文件中哪些可以清理")
                .build();

        AgentTypeEnum route = AgentChatReplayService.inferRoute(
                request,
                null,
                true,
                "我检查了符合条件的文件，没有发现明显的临时文件、空文件、重复副本或大型安装包。"
        );

        assertEquals(AgentTypeEnum.CLEANUP, route);
    }

    @Test
    void explicitDeleteFallbackRemainsDeleteFile() {
        AgentChatRequestDTO request = AgentChatRequestDTO.builder()
                .question("删除最近两天的文件")
                .build();

        AgentTypeEnum route = AgentChatReplayService.inferRoute(
                request, null, true, "没有找到符合条件的文件。"
        );

        assertEquals(AgentTypeEnum.DELETE_FILE, route);
    }
}
