package com.filemate.server.service;

import com.filemate.server.domain.vo.FileQueryPlanVO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.FileQueryIntent;
import com.filemate.server.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FileQueryPlanCacheTest {

    @Test
    void reusesClientRequestAndEnforcesOwner() {
        FileQueryPlanCache cache = new FileQueryPlanCache(
                Duration.ofMinutes(5),
                Clock.systemUTC()
        );
        AtomicInteger calls = new AtomicInteger();

        FileQueryPlanVO first = cache.getOrCreate(
                7L, "ACCOUNT", "request-id", "最近五张图片",
                () -> {
                    calls.incrementAndGet();
                    return plan("plan-id");
                }
        );
        FileQueryPlanVO replay = cache.getOrCreate(
                7L, "ACCOUNT", "request-id", "最近五张图片",
                () -> plan("other-plan")
        );

        assertSame(first, replay);
        assertEquals(1, calls.get());
        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> cache.resolve("plan-id", 8L, "ACCOUNT")
        );
        assertEquals(ApiErrorCode.FILE_QUERY_PLAN_NOT_OWNED, exception.getErrorCode());
    }

    @Test
    void reportsExpiredPlan() {
        FileQueryPlanCache cache = new FileQueryPlanCache(Duration.ZERO, Clock.systemUTC());
        cache.getOrCreate(
                7L, "ACCOUNT", "request-id", "最近五张图片",
                () -> plan("expired-plan")
        );

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> cache.resolve("expired-plan", 7L, "ACCOUNT")
        );

        assertEquals(ApiErrorCode.FILE_QUERY_PLAN_EXPIRED, exception.getErrorCode());
    }

    private static FileQueryPlanVO plan(String id) {
        return FileQueryPlanVO.builder()
                .queryPlanId(id)
                .intent(FileQueryIntent.SEARCH)
                .keywords(List.of())
                .categories(List.of())
                .favoriteOnly(false)
                .limit(5)
                .confidence(1.0)
                .build();
    }
}
