package com.filemate.server.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import com.filemate.server.domain.dto.PlanDecisionDTO;
import com.filemate.server.domain.dto.PlanExecutionStartDTO;
import com.filemate.server.domain.dto.PlanResultDTO;
import com.filemate.server.domain.po.FmAgentPlan;
import com.filemate.server.domain.po.FmAgentPlanItem;
import com.filemate.server.domain.po.FmConversation;
import com.filemate.server.domain.vo.PlanExecutionStartVO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.AgentAction;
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
    public PlanExecutionStartVO startExecution(
            String planId,
            PlanExecutionStartDTO request,
            Long principalId,
            String principalType
    ) {
        FmAgentPlan plan = findOwnedPlan(planId, principalId, principalType);
        Instant now = Instant.now();

        if ("EXECUTING".equals(plan.getStatus())) {
            return resolveExistingExecutionClaim(plan, request.getClientExecutionId());
        }
        if (plan.getExpiresAt() != null && plan.getExpiresAt().isBefore(now)) {
            if ("PROPOSED".equals(plan.getStatus()) || "CONFIRMED".equals(plan.getStatus())) {
                plan.setStatus("EXPIRED");
                planMapper.updateById(plan);
            }
            throw new BusinessException(ApiErrorCode.PLAN_EXPIRED);
        }

        String expectedStatus = Boolean.TRUE.equals(plan.getRequiresConfirmation())
                ? "CONFIRMED" : "PROPOSED";
        if (!expectedStatus.equals(plan.getStatus())) {
            throw new BusinessException(
                    ApiErrorCode.PLAN_ALREADY_DECIDED,
                    "当前计划状态不允许开始执行"
            );
        }

        // 条件更新保证两个执行认领并发到达时只有一个能够进入 EXECUTING。
        int updated = planMapper.update(
                null,
                new LambdaUpdateWrapper<FmAgentPlan>()
                        .eq(FmAgentPlan::getId, plan.getId())
                        .eq(FmAgentPlan::getStatus, expectedStatus)
                        .isNull(FmAgentPlan::getClientExecutionId)
                        .set(FmAgentPlan::getStatus, "EXECUTING")
                        .set(FmAgentPlan::getClientExecutionId, request.getClientExecutionId())
                        .set(FmAgentPlan::getExecutionStartedAt, now)
        );
        if (updated == 1) {
            return executionStartResult(planId, true, now);
        }

        // 并发请求可能刚刚完成认领，重新读取后按 clientExecutionId 判断是否为幂等重试。
        FmAgentPlan current = findOwnedPlan(planId, principalId, principalType);
        return resolveExistingExecutionClaim(current, request.getClientExecutionId());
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
        if (!"EXECUTING".equals(plan.getStatus())) {
            throw new BusinessException(
                    ApiErrorCode.PLAN_ALREADY_DECIDED,
                    "计划尚未进入执行状态，不能回传执行结果"
            );
        }

        List<FmAgentPlanItem> storedItems = itemMapper.selectList(
                new LambdaQueryWrapper<FmAgentPlanItem>()
                        .eq(FmAgentPlanItem::getPlanId, plan.getId())
        );
        if (AgentAction.CREATE_VIRTUAL_CATEGORY.name().equals(plan.getActionType())) {
            validateCategoryCreationResult(request, storedItems);
            plan.setStatus(request.getStatus());
            plan.setExecutedAt(request.getCompletedAt());
            plan.setResultSummary(serializeResult(request));
            planMapper.updateById(plan);
            return;
        }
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

    private void validateCategoryCreationResult(
            PlanResultDTO request,
            List<FmAgentPlanItem> storedItems
    ) {
        if (!storedItems.isEmpty() || !request.getItems().isEmpty()) {
            throw new BusinessException(
                    ApiErrorCode.VALIDATION_ERROR,
                    "Category creation result cannot contain file items"
            );
        }
        if (!"SUCCEEDED".equals(request.getStatus())
                && !"FAILED".equals(request.getStatus())) {
            throw new BusinessException(
                    ApiErrorCode.VALIDATION_ERROR,
                    "Category creation only accepts SUCCEEDED or FAILED"
            );
        }
        if ("FAILED".equals(request.getStatus())
                && (request.getErrorCode() == null
                || request.getErrorCode().isBlank())) {
            throw new BusinessException(
                    ApiErrorCode.VALIDATION_ERROR,
                    "Category creation failure requires a plan-level errorCode"
            );
        }
    }

    private PlanExecutionStartVO resolveExistingExecutionClaim(
            FmAgentPlan plan,
            String clientExecutionId
    ) {
        if (!"EXECUTING".equals(plan.getStatus())) {
            throw new BusinessException(
                    ApiErrorCode.PLAN_ALREADY_DECIDED,
                    "当前计划状态不允许开始执行"
            );
        }
        if (!clientExecutionId.equals(plan.getClientExecutionId())) {
            throw new BusinessException(ApiErrorCode.PLAN_EXECUTION_CLAIMED);
        }
        return executionStartResult(
                plan.getPublicId(),
                false,
                plan.getExecutionStartedAt()
        );
    }

    private PlanExecutionStartVO executionStartResult(
            String planId,
            boolean startedNow,
            Instant startedAt
    ) {
        return PlanExecutionStartVO.builder()
                .planId(planId)
                .status("EXECUTING")
                .executionGranted(true)
                .startedNow(startedNow)
                .startedAt(startedAt)
                .build();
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
