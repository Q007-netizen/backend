package com.filemate.server.support.agent;

import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.dto.DeleteFileIntentDTO;
import com.filemate.server.enums.FileQueryTimeField;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FileSearchSemanticNormalizerTest {

    private final FileSearchSemanticNormalizer normalizer =
            new FileSearchSemanticNormalizer();

    @Test
    void todayNewAndSmallerThanTenKbUsesDiscoveredDateAndStrictByteLimit() {
        DeleteFileIntentDTO intent = new DeleteFileIntentDTO();
        intent.setDateFrom("2020-01-01");
        intent.setDateTo("2020-01-01");
        intent.setSizeMax(10_000L);
        AgentChatRequestDTO request = AgentChatRequestDTO.builder()
                .question("帮我删除今天新增的小于10kb的文件")
                .timezone("Asia/Shanghai")
                .clientNow("2026-08-12T01:30:00Z")
                .build();

        normalizer.normalize(intent, request);

        assertEquals("2026-08-12", intent.getDateFrom());
        assertEquals("2026-08-12", intent.getDateTo());
        assertEquals(FileQueryTimeField.DISCOVERED_AT, intent.getTimeField());
        assertEquals(10_239L, intent.getSizeMax());
    }

    @Test
    void recentTwoDaysUsesClientTimezoneNaturalDays() {
        DeleteFileIntentDTO intent = new DeleteFileIntentDTO();
        AgentChatRequestDTO request = AgentChatRequestDTO.builder()
                .question("删除最近两天修改过的大于1MB的文件")
                .timezone("Asia/Shanghai")
                .clientNow("2026-08-12T01:30:00Z")
                .build();

        normalizer.normalize(intent, request);

        assertEquals("2026-08-11", intent.getDateFrom());
        assertEquals("2026-08-12", intent.getDateTo());
        assertEquals(FileQueryTimeField.MODIFIED_AT, intent.getTimeField());
        assertEquals(1_048_577L, intent.getSizeMin());
    }
}
