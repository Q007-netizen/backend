package com.filemate.server.support.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.filemate.server.domain.po.FmAgentPlan;
import com.filemate.server.domain.po.FmAgentPlanItem;
import com.filemate.server.domain.po.FmConversation;
import com.filemate.server.mapper.FmAgentPlanItemMapper;
import com.filemate.server.mapper.FmAgentPlanMapper;
import com.filemate.server.mapper.FmConversationMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** 获取当前主体未完成计划中的文件身份，供 CLEANUP 规则统一保护。 */
@Service
@RequiredArgsConstructor
public class CleanupPlanProtectionService {

    private static final Set<String> ACTIVE_PLAN_STATUSES = Set.of(
            "PROPOSED", "CONFIRMED", "EXECUTING");

    private final FmConversationMapper conversationMapper;
    private final FmAgentPlanMapper planMapper;
    private final FmAgentPlanItemMapper planItemMapper;

    public Set<CleanupSuggestionRuleEngine.FileIdentity> findProtectedIdentities(
            Long internalDeviceId,
            Long principalId,
            String principalType
    ) {
        if (internalDeviceId == null || principalId == null || principalType == null) {
            return Set.of();
        }
        LambdaQueryWrapper<FmConversation> conversationQuery = new LambdaQueryWrapper<>();
        if ("ACCOUNT".equals(principalType)) {
            conversationQuery.eq(FmConversation::getUserId, principalId)
                    .isNull(FmConversation::getGuestId);
        } else if ("GUEST".equals(principalType)) {
            conversationQuery.eq(FmConversation::getGuestId, principalId)
                    .isNull(FmConversation::getUserId);
        } else {
            return Set.of();
        }
        List<Long> conversationIds = conversationMapper.selectList(conversationQuery).stream()
                .filter(conversation -> conversation.getDeletedAt() == null)
                .map(FmConversation::getId)
                .filter(id -> id != null)
                .toList();
        if (conversationIds.isEmpty()) return Set.of();

        Instant now = Instant.now();
        List<Long> planIds = planMapper.selectList(new QueryWrapper<FmAgentPlan>()
                        .in("conversation_id", conversationIds)
                        .in("status", ACTIVE_PLAN_STATUSES)
                        .and(wrapper -> wrapper.isNull("expires_at")
                                .or().gt("expires_at", now)))
                .stream()
                .map(FmAgentPlan::getId)
                .filter(id -> id != null)
                .toList();
        if (planIds.isEmpty()) return Set.of();

        return planItemMapper.selectList(new QueryWrapper<FmAgentPlanItem>()
                        .in("plan_id", planIds)
                        .eq("device_id", internalDeviceId)
                        .isNotNull("file_uid")
                        .isNotNull("local_file_id"))
                .stream()
                .filter(item -> item.getLocalFileId() != null && item.getLocalFileId() > 0)
                .filter(item -> isUuid(item.getFileUid()))
                .map(item -> new CleanupSuggestionRuleEngine.FileIdentity(
                        item.getDeviceId(), item.getFileUid(), item.getLocalFileId()))
                .collect(Collectors.toUnmodifiableSet());
    }

    private boolean isUuid(String value) {
        if (value == null || value.isBlank()) return false;
        try {
            UUID.fromString(value);
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
