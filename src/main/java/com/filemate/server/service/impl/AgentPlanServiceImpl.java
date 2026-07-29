package com.filemate.server.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import com.filemate.server.domain.dto.PlanDecisionDTO;
import com.filemate.server.domain.dto.PlanResultDTO;
import com.filemate.server.domain.po.FmAgentPlan;
import com.filemate.server.domain.po.FmAgentPlanItem;
import com.filemate.server.domain.po.FmConversation;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.FmAgentPlanItemMapper;
import com.filemate.server.mapper.FmAgentPlanMapper;
import com.filemate.server.mapper.FmConversationMapper;
import com.filemate.server.service.IAgentPlanService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

@Service
public class AgentPlanServiceImpl implements IAgentPlanService {

    private final FmAgentPlanMapper planMapper;
    private final FmAgentPlanItemMapper itemMapper;
    private final FmConversationMapper conversationMapper;
    private final ObjectMapper objectMapper;

    /**
     * 构造函数
     * @param planMapper
     * @param itemMapper
     * @param conversationMapper
     * @param objectMapper
     */
    public AgentPlanServiceImpl(
            FmAgentPlanMapper planMapper,
            FmAgentPlanItemMapper itemMapper,
            FmConversationMapper conversationMapper,
            ObjectMapper objectMapper
    ) {
        this.planMapper = planMapper;
        this.itemMapper = itemMapper;
        this.conversationMapper = conversationMapper;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    public void decide(
            String planId,
            PlanDecisionDTO request,
            Long principalId,
            String principalType
    ) {
        FmAgentPlan plan = findOwnedPlan(planId, principalId, principalType);
        if (plan.getExpiresAt() != null && plan.getExpiresAt().isBefore(Instant.now())) {
            if ("PROPOSED".equals(plan.getStatus())) {
                plan.setStatus("EXPIRED");
                planMapper.updateById(plan);
            }
            throw new BusinessException(ApiErrorCode.PLAN_EXPIRED);
        }
        if (!"PROPOSED".equals(plan.getStatus())) {
            throw new BusinessException(ApiErrorCode.PLAN_ALREADY_DECIDED);
        }

        plan.setStatus(request.getDecision());
        plan.setDecidedAt(request.getDecidedAt());
        planMapper.updateById(plan);
    }

    @Override
    @Transactional
    public void reportResult(
            String planId,
            PlanResultDTO request,
            Long principalId,
            String principalType
    ) {
        FmAgentPlan plan = findOwnedPlan(planId, principalId, principalType);
        boolean directlyExecutable = Boolean.FALSE.equals(plan.getRequiresConfirmation())
                && "PROPOSED".equals(plan.getStatus());
        if (!directlyExecutable
                && !"CONFIRMED".equals(plan.getStatus())
                && !"EXECUTING".equals(plan.getStatus())) {
            throw new BusinessException(
                    ApiErrorCode.PLAN_ALREADY_DECIDED,
                    "当前计划状态不允许回传执行结果"
            );
        }
        if (plan.getExpiresAt() != null && plan.getExpiresAt().isBefore(Instant.now())) {
            plan.setStatus("EXPIRED");
            planMapper.updateById(plan);
            throw new BusinessException(ApiErrorCode.PLAN_EXPIRED);
        }

        List<FmAgentPlanItem> storedItems = itemMapper.selectList(
                new LambdaQueryWrapper<FmAgentPlanItem>()
                        .eq(FmAgentPlanItem::getPlanId, plan.getId())
        );
        Map<Long, FmAgentPlanItem> itemsByFileId = new HashMap<>();
        for (FmAgentPlanItem item : storedItems) {
            itemsByFileId.put(item.getLocalFileId(), item);
        }
        if (request.getItems().size() != storedItems.size()) {
            throw new BusinessException(
                    ApiErrorCode.VALIDATION_ERROR,
                    "执行结果数量与计划文件数量不一致"
            );
        }
        HashSet<Long> returnedFileIds = new HashSet<>();
        for (PlanResultDTO.Item result : request.getItems()) {
            if (!returnedFileIds.add(result.getLocalFileId())) {
                throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, "同一文件不能重复回传执行结果");
            }
        }
        long successCount = request.getItems().stream().filter(PlanResultDTO.Item::isSuccess).count();
        boolean statusMatches = switch (request.getStatus()) {
            case "SUCCEEDED" -> successCount == request.getItems().size();
            case "FAILED" -> successCount == 0;
            case "PARTIAL_SUCCESS" -> successCount > 0 && successCount < request.getItems().size();
            default -> false;
        };
        if (!statusMatches) {
            throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, "计划状态与逐文件执行结果不一致");
        }

        Instant completedAt = request.getCompletedAt();
        for (PlanResultDTO.Item result : request.getItems()) {
            FmAgentPlanItem item = itemsByFileId.get(result.getLocalFileId());
            if (item == null) {
                throw new BusinessException(
                        ApiErrorCode.VALIDATION_ERROR,
                        "执行结果包含计划之外的文件"
                );
            }
            item.setExecutionStatus(result.isSuccess() ? "SUCCESS" : "FAILED");
            item.setErrorCode(result.getErrorCode());
            item.setErrorMessage(result.getMessage());
            item.setExecutedAt(completedAt);
            itemMapper.updateById(item);
        }

        plan.setStatus(request.getStatus());
        plan.setExecutedAt(completedAt);
        plan.setResultSummary(serializeResult(request));
        planMapper.updateById(plan);
    }

    private FmAgentPlan findOwnedPlan(
            String publicId,
            Long principalId,
            String principalType
    ) {
        FmAgentPlan plan = planMapper.selectOne(
                new LambdaQueryWrapper<FmAgentPlan>()
                        .eq(FmAgentPlan::getPublicId, publicId)
        );
        if (plan == null) {
            throw new BusinessException(ApiErrorCode.PLAN_NOT_FOUND);
        }
        FmConversation conversation = conversationMapper.selectById(plan.getConversationId());
        if (conversation == null || conversation.getDeletedAt() != null
                || !owns(conversation, principalId, principalType)) {
            throw new BusinessException(ApiErrorCode.PLAN_NOT_FOUND);
        }
        return plan;
    }

    private boolean owns(FmConversation conversation, Long principalId, String principalType) {
        return "ACCOUNT".equals(principalType)
                ? conversation.getUserId() != null && conversation.getUserId().equals(principalId)
                : conversation.getGuestId() != null && conversation.getGuestId().equals(principalId);
    }

    private String serializeResult(PlanResultDTO request) {
        try {
            return objectMapper.writeValueAsString(request);
        } catch (JacksonException ex) {
            throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, "无法序列化执行结果");
        }
    }
}
