package com.filemate.server.support.agent;

import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.dto.CleanupIntentDTO;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CleanupDateRangeResolverTest {

    private final CleanupDateRangeResolver resolver = new CleanupDateRangeResolver();

    @Test
    void recentTwoDaysUsesTwoNaturalDaysAcrossYearBoundary() {
        CleanupIntentDTO intent = new CleanupIntentDTO();
        AgentChatRequestDTO request = AgentChatRequestDTO.builder()
                .question("帮我查看最近两天的文件")
                .timezone("Asia/Shanghai")
                .clientNow("2026-01-01T01:00:00+08:00")
                .build();

        CleanupDateRangeResolver.DateRange range = resolver.resolve(intent, request);

        assertEquals(OffsetDateTime.parse("2025-12-30T16:00:00Z").toInstant().toEpochMilli(),
                range.fromMillis());
        assertEquals(OffsetDateTime.parse("2026-01-01T16:00:00Z").toInstant().toEpochMilli(),
                range.toExclusiveMillis());
    }

    @Test
    void yesterdayUsesClientTimezoneAcrossMonthBoundary() {
        CleanupIntentDTO intent = new CleanupIntentDTO();
        AgentChatRequestDTO request = AgentChatRequestDTO.builder()
                .question("查看昨天的文件")
                .timezone("Asia/Shanghai")
                .clientNow("2026-03-01T10:00:00+08:00")
                .build();

        CleanupDateRangeResolver.DateRange range = resolver.resolve(intent, request);

        assertEquals(OffsetDateTime.parse("2026-02-27T16:00:00Z").toInstant().toEpochMilli(),
                range.fromMillis());
        assertEquals(OffsetDateTime.parse("2026-02-28T16:00:00Z").toInstant().toEpochMilli(),
                range.toExclusiveMillis());
    }
}
