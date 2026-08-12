package com.filemate.server.support.agent;

import com.filemate.server.domain.dto.AgentModelOutputDTO;
import com.filemate.server.domain.dto.CandidateFileDTO;
import com.filemate.server.enums.AgentAction;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 第二阶段操作计划的通用结构校验器；动作专属 parameters 规则由后续校验器负责。
 */
@Component
public class AgentPlanOutputValidator {

    public ValidatedAgentPlan validate(
            AgentModelOutputDTO.Plan modelPlan,
            List<CandidateFileDTO> candidates,
            String responseMode
    ) {
        if ("ANSWER_ONLY".equals(responseMode)) {
            return null;
        }
        if (modelPlan == null) {
            if ("PLAN_ONLY".equals(responseMode)) {
                throw invalid("Agent 未返回操作计划");
            }
            return null;
        }
        if (modelPlan.getAction() == null || modelPlan.getAction() == AgentAction.ANSWER_ONLY) {
            throw invalid("plan.action 不能为空或 ANSWER_ONLY");
        }

        String summary = modelPlan.getSummary() == null ? "" : modelPlan.getSummary().trim();
        if (summary.isEmpty() || summary.length() > 500) {
            throw invalid("plan.summary 必须为 1 到 500 个字符");
        }
        String reason = modelPlan.getReason() == null ? null : modelPlan.getReason().trim();
        if (reason != null && reason.length() > 2_000) {
            throw invalid("plan.reason 不能超过 2000 个字符");
        }

        List<Long> affectedIds = validateAffectedIds(
                modelPlan.getAffectedFileIds(),
                candidates == null ? Collections.emptyList() : candidates,
                modelPlan.getAction()
        );
        Map<String, Object> parameters = modelPlan.getParameters() == null
                ? Collections.emptyMap()
                : new LinkedHashMap<>(modelPlan.getParameters());
        parameters = validateActionParameters(
                modelPlan.getAction(),
                parameters,
                affectedIds
        );
        boolean requiresConfirmation = modelPlan.getAction().isMutation()
                || Boolean.TRUE.equals(modelPlan.getRequiresConfirmation());

        return new ValidatedAgentPlan(
                modelPlan.getAction(),
                summary,
                reason,
                affectedIds,
                parameters,
                requiresConfirmation
        );
    }

    private List<Long> validateAffectedIds(
            List<Long> rawIds,
            List<CandidateFileDTO> candidates,
            AgentAction action
    ) {
        List<Long> affectedIds = rawIds == null
                ? Collections.emptyList() : new ArrayList<>(rawIds);
        if (affectedIds.size() > 30) {
            throw invalid("affectedFileIds 不能超过 30 个");
        }
        if (action.isMutation()
                && action != AgentAction.CREATE_VIRTUAL_CATEGORY
                && affectedIds.isEmpty()) {
            throw invalid("变更计划必须包含 affectedFileIds");
        }

        Set<Long> uniqueIds = new HashSet<>();
        for (Long fileId : affectedIds) {
            if (fileId == null || fileId <= 0) {
                throw invalid("affectedFileIds 必须是正整数");
            }
            if (!uniqueIds.add(fileId)) {
                throw invalid("affectedFileIds 不能重复");
            }
        }

        Set<Long> candidateIds = new HashSet<>();
        for (CandidateFileDTO candidate : candidates) {
            if (candidate != null && candidate.getLocalId() != null) {
                candidateIds.add(candidate.getLocalId());
            }
        }
        if (!candidateIds.containsAll(affectedIds)) {
            throw invalid("操作计划引用了候选列表之外的文件");
        }
        return List.copyOf(affectedIds);
    }

    /**
     * 把模型的开放 parameters 收敛为 Android 能直接执行的安全参数。
     * 真实目录 URI 永远不由模型生成，MOVE 只保留 USER_PICKER 意图。
     */
    private Map<String, Object> validateActionParameters(
            AgentAction action,
            Map<String, Object> rawParameters,
            List<Long> affectedIds
    ) {
        return switch (action) {
            case RENAME -> {
                requireOnly(rawParameters, Set.of("newName"));
                if (affectedIds.size() != 1) {
                    throw invalid("重命名计划必须且只能包含一个文件");
                }
                String newName = requiredString(rawParameters, "newName", 255);
                if (".".equals(newName) || "..".equals(newName)
                        || newName.contains("/") || newName.contains("\\")
                        || newName.chars().anyMatch(Character::isISOControl)) {
                    throw invalid("newName 不能包含路径分隔符");
                }
                yield immutableParameters(Map.of("newName", newName));
            }
            case MOVE -> {
                for (String key : rawParameters.keySet()) {
                    String normalizedKey = key.toLowerCase();
                    if (normalizedKey.contains("uri") || normalizedKey.contains("path")) {
                        throw invalid("MOVE 参数不能包含 URI 或文件系统路径");
                    }
                }
                requireOnly(rawParameters, Set.of("targetMode"));
                Object targetMode = rawParameters.get("targetMode");
                if (targetMode != null && !"USER_PICKER".equals(targetMode.toString())) {
                    throw invalid("MOVE.targetMode 必须是 USER_PICKER");
                }
                yield immutableParameters(Map.of("targetMode", "USER_PICKER"));
            }
            case MOVE_TO_TRASH -> {
                requireOnly(rawParameters, Collections.emptySet());
                yield Collections.emptyMap();
            }
            case TOGGLE_FAVORITE -> {
                requireOnly(rawParameters, Set.of("favorite"));
                Object favorite = rawParameters.get("favorite");
                if (!(favorite instanceof Boolean)) {
                    throw invalid("收藏计划必须提供布尔参数 favorite");
                }
                yield immutableParameters(Map.of("favorite", favorite));
            }
            case ADD_TO_VIRTUAL_CATEGORY, REMOVE_FROM_VIRTUAL_CATEGORY -> {
                requireOnly(
                        rawParameters,
                        Set.of("categoryId", "categoryName", "createIfMissing")
                );
                String categoryId = optionalString(rawParameters, "categoryId", 64);
                String categoryName = optionalString(rawParameters, "categoryName", 20);
                if (categoryId == null && categoryName == null) {
                    throw invalid("虚拟分类计划必须提供 categoryId 或 categoryName");
                }
                LinkedHashMap<String, Object> normalized = new LinkedHashMap<>();
                if (categoryId != null) {
                    normalized.put("categoryId", categoryId);
                }
                if (categoryName != null) {
                    normalized.put("categoryName", categoryName);
                }
                boolean createIfMissing = action == AgentAction.ADD_TO_VIRTUAL_CATEGORY
                        && !Boolean.FALSE.equals(rawParameters.get("createIfMissing"));
                normalized.put("createIfMissing", createIfMissing);
                yield immutableParameters(normalized);
            }
            case CREATE_VIRTUAL_CATEGORY -> {
                requireOnly(rawParameters, Set.of("categoryName"));
                if (!affectedIds.isEmpty()) {
                    throw invalid("Category creation cannot contain affectedFileIds");
                }
                String categoryName = requiredString(rawParameters, "categoryName", 20);
                yield immutableParameters(Map.of("categoryName", categoryName));
            }
            default -> immutableParameters(rawParameters);
        };
    }

    private void requireOnly(Map<String, Object> parameters, Set<String> allowedKeys) {
        for (String key : parameters.keySet()) {
            if (!allowedKeys.contains(key)) {
                throw invalid("当前操作不支持参数: " + key);
            }
        }
    }

    private String requiredString(
            Map<String, Object> parameters,
            String key,
            int maxLength
    ) {
        String value = optionalString(parameters, key, maxLength);
        if (value == null) {
            throw invalid("操作计划缺少参数: " + key);
        }
        return value;
    }

    private String optionalString(
            Map<String, Object> parameters,
            String key,
            int maxLength
    ) {
        Object raw = parameters.get(key);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String value)) {
            throw invalid(key + " 必须是字符串");
        }
        String normalized = value.trim();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw invalid(key + " 长度必须为 1 到 " + maxLength + " 个字符");
        }
        return normalized;
    }

    private Map<String, Object> immutableParameters(Map<String, Object> parameters) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
    }

    private BusinessException invalid(String message) {
        return new BusinessException(ApiErrorCode.AGENT_OUTPUT_INVALID, message);
    }

    public record ValidatedAgentPlan(
            AgentAction action,
            String summary,
            String reason,
            List<Long> affectedFileIds,
            Map<String, Object> parameters,
            boolean requiresConfirmation
    ) {
    }
}
