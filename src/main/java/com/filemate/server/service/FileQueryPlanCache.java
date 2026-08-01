package com.filemate.server.service;

import com.filemate.server.domain.vo.FileQueryPlanVO;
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
 * 查询计划的短期内存缓存；不保存 API Key，也不写入会话消息。
 */
@Component
public class FileQueryPlanCache {

    private final Duration ttl;
    private final Clock clock;
    private final Map<String, Entry> plans = new ConcurrentHashMap<>();
    private final Map<String, String> requestPlans = new ConcurrentHashMap<>();
    private final Map<String, Object> requestLocks = new ConcurrentHashMap<>();

    @Autowired
    public FileQueryPlanCache(
            @Value("${filemate.agent.query-plan-ttl-seconds:300}") long ttlSeconds
    ) {
        this(Duration.ofSeconds(Math.max(1, ttlSeconds)), Clock.systemUTC());
    }

    FileQueryPlanCache(Duration ttl, Clock clock) {
        this.ttl = ttl;
        this.clock = clock;
    }

    /**
     * 同一主体和 clientRequestId 在 TTL 内复用结果。同步范围保证并发重试不重复调用模型。
     */
    public FileQueryPlanVO getOrCreate(
            Long principalId,
            String principalType,
            String clientRequestId,
            String originalContent,
            Supplier<FileQueryPlanVO> creator
    ) {
        String owner = owner(principalType, principalId);
        String requestKey = owner + ":" + clientRequestId;
        Object requestLock = requestLocks.computeIfAbsent(requestKey, key -> new Object());
        synchronized (requestLock) {
            String existingId = requestPlans.get(requestKey);
            Entry existing = existingId == null ? null : plans.get(existingId);
            if (existing != null && existing.expiresAt().isAfter(clock.instant())) {
                if (!existing.originalContent().equals(originalContent.trim())) {
                    throw new BusinessException(
                            ApiErrorCode.FILE_QUERY_PLAN_INVALID,
                            "clientRequestId 已被不同的用户命令使用"
                    );
                }
                return existing.plan();
            }

            FileQueryPlanVO plan = creator.get();
            Entry entry = new Entry(
                    owner,
                    originalContent.trim(),
                    plan,
                    clock.instant().plus(ttl)
            );
            plans.put(plan.getQueryPlanId(), entry);
            requestPlans.put(requestKey, plan.getQueryPlanId());
            cleanupOldTombstones();
            return plan;
        }
    }

    /**
     * 第二阶段读取时验证主体和 TTL；过期记录短暂保留以返回明确错误。
     */
    public ResolvedQueryPlan resolve(
            String queryPlanId,
            Long principalId,
            String principalType
    ) {
        Entry entry = plans.get(queryPlanId);
        if (entry == null) {
            throw new BusinessException(
                    ApiErrorCode.FILE_QUERY_PLAN_INVALID,
                    "queryPlanId 不存在"
            );
        }
        if (!entry.owner().equals(owner(principalType, principalId))) {
            throw new BusinessException(ApiErrorCode.FILE_QUERY_PLAN_NOT_OWNED);
        }
        if (!entry.expiresAt().isAfter(clock.instant())) {
            throw new BusinessException(ApiErrorCode.FILE_QUERY_PLAN_EXPIRED);
        }
        return new ResolvedQueryPlan(entry.plan(), entry.originalContent());
    }

    private void cleanupOldTombstones() {
        Instant removeBefore = clock.instant().minus(ttl);
        plans.entrySet().removeIf(item -> item.getValue().expiresAt().isBefore(removeBefore));
        requestPlans.entrySet().removeIf(item -> !plans.containsKey(item.getValue()));
        requestLocks.keySet().removeIf(key -> !requestPlans.containsKey(key));
    }

    private String owner(String principalType, Long principalId) {
        return principalType + ":" + principalId;
    }

    public record ResolvedQueryPlan(FileQueryPlanVO plan, String originalContent) {
    }

    /**
     * 缓存条目。
     */
    private record Entry(
            String owner, // 所有者
            String originalContent,
            FileQueryPlanVO plan,
            Instant expiresAt
    ) {
    }
}
