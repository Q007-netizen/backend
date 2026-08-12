package com.filemate.server.support.agent;

import com.filemate.server.domain.vo.ActivityQueryPlanVO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * 时间线查询计划的短期内存缓存。计划与主体绑定，不持久化 API Key 或手机活动数据。
 */
@Component
public class ActivityQueryPlanCache {

    private final Duration ttl;
    private final Clock clock;
    private final Map<String, Entry> plans = new ConcurrentHashMap<>();
    private final Map<String, String> requestPlans = new ConcurrentHashMap<>();
    private final Map<String, Object> requestLocks = new ConcurrentHashMap<>();

    @Autowired
    public ActivityQueryPlanCache(
            @Value("${filemate.agent.query-plan-ttl-seconds:300}") long ttlSeconds
    ) {
        this(Duration.ofSeconds(Math.max(1, ttlSeconds)), Clock.systemUTC());
    }

    ActivityQueryPlanCache(Duration ttl, Clock clock) {
        this.ttl = ttl;
        this.clock = clock;
    }

    public ActivityQueryPlanVO getOrCreate(
            Long principalId,
            String principalType,
            String clientRequestId,
            String originalContent,
            Supplier<ActivityQueryPlanVO> creator
    ) {
        String owner = owner(principalType, principalId);
        String requestKey = owner + ":" + clientRequestId;
        Object requestLock = requestLocks.computeIfAbsent(requestKey, key -> new Object());
        synchronized (requestLock) {
            String existingId = requestPlans.get(requestKey);
            Entry existing = existingId == null ? null : plans.get(existingId);
            if (existing != null && existing.expiresAt().isAfter(clock.instant())) {
                if (!existing.originalContent().equals(originalContent.trim())) {
                    throw invalid("clientRequestId 已被不同的活动查询使用");
                }
                return existing.plan();
            }

            ActivityQueryPlanVO plan = creator.get();
            plans.put(
                    plan.getActivityQueryPlanId(),
                    new Entry(owner, originalContent.trim(), plan, clock.instant().plus(ttl))
            );
            requestPlans.put(requestKey, plan.getActivityQueryPlanId());
            cleanup();
            return plan;
        }
    }

    public ResolvedActivityQueryPlan resolve(
            String activityQueryPlanId,
            Long principalId,
            String principalType
    ) {
        Entry entry = plans.get(activityQueryPlanId);
        if (entry == null) {
            throw invalid("activityQueryPlanId 不存在");
        }
        if (!entry.owner().equals(owner(principalType, principalId))) {
            throw new BusinessException(ApiErrorCode.FILE_QUERY_PLAN_NOT_OWNED);
        }
        if (!entry.expiresAt().isAfter(clock.instant())) {
            throw new BusinessException(ApiErrorCode.FILE_QUERY_PLAN_EXPIRED);
        }
        return new ResolvedActivityQueryPlan(entry.plan(), entry.originalContent());
    }

    private void cleanup() {
        Instant removeBefore = clock.instant().minus(ttl);
        plans.entrySet().removeIf(item -> item.getValue().expiresAt().isBefore(removeBefore));
        requestPlans.entrySet().removeIf(item -> !plans.containsKey(item.getValue()));
        requestLocks.keySet().removeIf(key -> !requestPlans.containsKey(key));
    }

    private String owner(String principalType, Long principalId) {
        return principalType + ":" + principalId;
    }

    private BusinessException invalid(String message) {
        return new BusinessException(ApiErrorCode.FILE_QUERY_PLAN_INVALID, message);
    }

    public record ResolvedActivityQueryPlan(
            ActivityQueryPlanVO plan,
            String originalContent
    ) {
    }

    private record Entry(
            String owner,
            String originalContent,
            ActivityQueryPlanVO plan,
            Instant expiresAt
    ) {
    }
}
