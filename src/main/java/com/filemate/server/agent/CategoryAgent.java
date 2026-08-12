package com.filemate.server.agent;

import com.filemate.server.config.AIProperties;
import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.dto.AgentModelOutputDTO;
import com.filemate.server.domain.dto.CategoryIntentDTO;
import com.filemate.server.domain.dto.VirtualCategorySummaryDTO;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.domain.vo.AgentChatResponseVO;
import com.filemate.server.domain.vo.AgentPlanVO;
import com.filemate.server.enums.AgentAction;
import com.filemate.server.enums.AgentTypeEnum;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.support.agent.AgentPlanOutputValidator;
import com.filemate.server.support.agent.ConversationFileListContext;
import com.filemate.server.support.agent.FileSearchService;
import com.filemate.server.support.agent.FileSearchIntentValidator;
import com.filemate.server.support.agent.OperationAgentMapper;
import com.filemate.server.support.agent.OperationIntentParser;
import com.filemate.server.support.agent.OperationTargetResolver;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Manages Android-local virtual categories without modifying physical files. */
@Slf4j
@Component
public class CategoryAgent extends AbstractAgent {

    @Resource private AIProperties aiProperties;
    @Resource private OperationIntentParser intentParser;
    @Resource private FileSearchService fileSearchService;
    @Resource private FileSearchIntentValidator searchIntentValidator;
    @Resource private OperationTargetResolver targetResolver;
    @Resource private AgentPlanOutputValidator planOutputValidator;
    // ════════════════════════════════════════════════════════════════════
    // 【新增 2026-08-06】上一轮文件列表上下文
    // 支持"第 N 个/刚才那个"（targetItemIndex）与"这些/全部"（targetFromPreviousList）
    // 跨轮引用，避免加入/移出分类时重新全量搜索。
    // ════════════════════════════════════════════════════════════════════
    @Resource private ConversationFileListContext fileListContext;

    @Override
    public AgentChatResponseVO process(
            String conversationId,
            AgentChatRequestDTO request,
            Long internalDeviceId,
            String deepSeekApiKey,
            Long principalId,
            String principalType
    ) {
        List<ConversationFileListContext.FileRefEntry> previousFiles =
                fileListContext.loadRecentSearchResult(conversationId, internalDeviceId);
        String rawIntent = invokeStructuredModel(
                conversationId, request, deepSeekApiKey, principalId, principalType, previousFiles);
        CategoryIntentDTO intent;
        try {
            intent = intentParser.parse(rawIntent, CategoryIntentDTO.class);
        } catch (BusinessException exception) {
            log.warn("Failed to parse category intent: {}", exception.getMessage());
            return answerResponse(
                    conversationId, request, internalDeviceId, principalId, principalType,
                    "没有正确理解分类操作，请说明要创建、加入或移出的分类名称。"
            );
        }

        AgentAction action = parseAction(intent.getAction());
        List<VirtualCategorySummaryDTO> categories = request.getVirtualCategories() == null
                ? List.of() : request.getVirtualCategories();
        if (action == AgentAction.CREATE_VIRTUAL_CATEGORY) {
            if (request.getSelectedFileUids() != null && !request.getSelectedFileUids().isEmpty()) {
                throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, "创建空分类不能携带 selectedFileUids");
            }
            String categoryName = normalizeCategoryName(intent.getCategoryName());
            if (findByName(categories, categoryName) != null) {
                return answerResponse(
                        conversationId, request, internalDeviceId, principalId, principalType,
                        "已存在同名分类“" + categoryName + "”，无需重复创建。"
                );
            }
            return createPlanResponse(
                    conversationId, request, internalDeviceId, principalId, principalType,
                    action, List.of(), Map.of("categoryName", categoryName),
                    "创建虚拟分类“" + categoryName + "”",
                    "确认后会在 Android 本地创建分类“" + categoryName + "”。"
            );
        }

        if (action != AgentAction.ADD_TO_VIRTUAL_CATEGORY
                && action != AgentAction.REMOVE_FROM_VIRTUAL_CATEGORY) {
            return answerResponse(
                    conversationId, request, internalDeviceId, principalId, principalType,
                    "当前仅支持创建分类、加入分类和移出分类。"
            );
        }

        CategoryReference category = resolveCategory(intent, categories, action);
        TargetResolution targetResolution = resolveTargets(
                conversationId, request, internalDeviceId, principalId, principalType, intent,
                previousFiles
        );
        if (targetResolution.response() != null) {
            return targetResolution.response();
        }
        List<FmCloudFileIndex> targets = targetResolution.files();

        LinkedHashMap<String, Object> parameters = new LinkedHashMap<>();
        if (category.categoryId() != null) {
            parameters.put("categoryId", category.categoryId());
        }
        parameters.put("categoryName", category.categoryName());
        parameters.put("createIfMissing", category.createIfMissing());
        String verb = action == AgentAction.ADD_TO_VIRTUAL_CATEGORY ? "加入" : "移出";
        return createPlanResponse(
                conversationId, request, internalDeviceId, principalId, principalType,
                action, targets, parameters,
                "将 " + targets.size() + " 个文件" + verb + "分类“" + category.categoryName() + "”",
                "确认后会在 Android 本地将 " + targets.size() + " 个文件" + verb
                        + "分类“" + category.categoryName() + "”。"
        );
    }

    private TargetResolution resolveTargets(
            String conversationId,
            AgentChatRequestDTO request,
            Long internalDeviceId,
            Long principalId,
            String principalType,
            CategoryIntentDTO intent,
            List<ConversationFileListContext.FileRefEntry> previousFiles
    ) {
        if (request.getSelectedFileUids() != null && !request.getSelectedFileUids().isEmpty()) {
            return new TargetResolution(
                    targetResolver.resolveSelected(request.getSelectedFileUids(), internalDeviceId),
                    null
            );
        }
        // 上一轮文件列表引用（单个序号 / 整批）不经过全新搜索。
        if (intent.getTargetItemIndex() != null
                || Boolean.TRUE.equals(intent.getTargetFromPreviousList())) {
            if (previousFiles.isEmpty()) {
                return new TargetResolution(List.of(), answerResponse(
                        conversationId, request, internalDeviceId, principalId, principalType,
                        "没有找到可引用的上一步文件列表，请直接指定目标文件或重新查找。"
                ));
            }
            List<String> targetUids;
            if (intent.getTargetItemIndex() != null) {
                int refIndex = intent.getTargetItemIndex();
                if (refIndex < 1 || refIndex > previousFiles.size()) {
                    return new TargetResolution(List.of(), answerResponse(
                            conversationId, request, internalDeviceId, principalId, principalType,
                            "没有找到可引用的上一步文件列表，请直接指定目标文件或重新查找。"
                    ));
                }
                targetUids = List.of(previousFiles.get(refIndex - 1).fileUid());
            } else {
                targetUids = previousFiles.stream()
                        .map(ConversationFileListContext.FileRefEntry::fileUid)
                        .toList();
            }
            try {
                return new TargetResolution(
                        targetResolver.resolveSelected(targetUids, internalDeviceId),
                        null
                );
            } catch (BusinessException exception) {
                return new TargetResolution(List.of(), answerResponse(
                        conversationId, request, internalDeviceId, principalId, principalType,
                        "上一步选中的文件已失效，请重新查找或选择目标文件。"
                ));
            }
        }
        List<FmCloudFileIndex> matched;
        try {
            searchIntentValidator.validateOperation(intent, true);
            matched = fileSearchService.searchForOperation(intent, internalDeviceId);
        } catch (BusinessException exception) {
            if (exception.getErrorCode() == ApiErrorCode.VALIDATION_ERROR
                    || exception.getErrorCode() == ApiErrorCode.FILE_QUERY_PLAN_INVALID
                    || exception.getErrorCode() == ApiErrorCode.FILE_QUERY_PLAN_UNSUPPORTED) {
                return new TargetResolution(List.of(), answerResponse(
                        conversationId, request, internalDeviceId, principalId, principalType,
                        "文件筛选条件无效，请重新说明目标文件。"
                ));
            }
            throw exception;
        }
        OperationTargetResolver.Resolution resolution = targetResolver.resolveNatural(
                matched, intent.getScope(), true
        );
        if (resolution.status() == OperationTargetResolver.ResolutionStatus.READY) {
            return new TargetResolution(resolution.files(), null);
        }
        String answer = switch (resolution.status()) {
            case NO_MATCH -> "没有找到匹配的文件。";
            case AMBIGUOUS -> "找到多个匹配文件，请先选择目标文件。";
            case TOO_MANY -> "匹配文件超过 30 个，请缩小筛选范围。";
            case NOT_EXECUTABLE -> "部分文件尚未完成本地 ID 同步，请稍后重试。";
            default -> throw new IllegalStateException("Unexpected target resolution");
        };
        if (resolution.status() == OperationTargetResolver.ResolutionStatus.NO_MATCH) {
            return new TargetResolution(List.of(), answerResponse(
                    conversationId, request, internalDeviceId, principalId, principalType, answer
            ));
        }
        return new TargetResolution(List.of(), candidateResponse(
                conversationId, request, internalDeviceId, principalId, principalType,
                resolution.files(), answer
        ));
    }

    private CategoryReference resolveCategory(
            CategoryIntentDTO intent,
            List<VirtualCategorySummaryDTO> categories,
            AgentAction action
    ) {
        VirtualCategorySummaryDTO byId = findById(categories, intent.getCategoryId());
        String rawName = intent.getCategoryName();
        VirtualCategorySummaryDTO byName = rawName == null ? null : findByName(categories, rawName.trim());

        if (intent.getCategoryId() != null && byId == null) {
            throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, "指定的虚拟分类不存在");
        }
        if (byId != null && rawName != null
                && !byId.getCategoryName().equalsIgnoreCase(rawName.trim())) {
            throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, "分类 ID 与名称不匹配");
        }
        VirtualCategorySummaryDTO existing = byId != null ? byId : byName;
        if (existing != null) {
            return new CategoryReference(
                    existing.getCategoryId(), existing.getCategoryName(), false
            );
        }

        String categoryName = normalizeCategoryName(rawName);
        boolean createIfMissing = action == AgentAction.ADD_TO_VIRTUAL_CATEGORY
                && Boolean.TRUE.equals(intent.getCreateIfMissing());
        if (!createIfMissing) {
            throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, "指定的虚拟分类不存在");
        }
        return new CategoryReference(null, categoryName, true);
    }

    private AgentAction parseAction(String rawAction) {
        if (rawAction == null) {
            return AgentAction.ANSWER_ONLY;
        }
        try {
            return AgentAction.valueOf(rawAction.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return AgentAction.ANSWER_ONLY;
        }
    }

    private String normalizeCategoryName(String rawName) {
        if (rawName == null || rawName.trim().isEmpty() || rawName.trim().length() > 20) {
            throw new BusinessException(
                    ApiErrorCode.VALIDATION_ERROR,
                    "分类名称去除首尾空格后必须为 1 至 20 个字符"
            );
        }
        return rawName.trim();
    }

    private VirtualCategorySummaryDTO findById(
            List<VirtualCategorySummaryDTO> categories,
            String categoryId
    ) {
        if (categoryId == null || categoryId.isBlank()) {
            return null;
        }
        return categories.stream()
                .filter(category -> categoryId.trim().equals(category.getCategoryId()))
                .findFirst()
                .orElse(null);
    }

    private VirtualCategorySummaryDTO findByName(
            List<VirtualCategorySummaryDTO> categories,
            String categoryName
    ) {
        if (categoryName == null || categoryName.isBlank()) {
            return null;
        }
        return categories.stream()
                .filter(category -> categoryName.trim().equalsIgnoreCase(category.getCategoryName()))
                .findFirst()
                .orElse(null);
    }

    private AgentChatResponseVO createPlanResponse(
            String conversationId,
            AgentChatRequestDTO request,
            Long internalDeviceId,
            Long principalId,
            String principalType,
            AgentAction action,
            List<FmCloudFileIndex> files,
            Map<String, Object> parameters,
            String summary,
            String answer
    ) {
        AgentModelOutputDTO.Plan serverPlan = new AgentModelOutputDTO.Plan();
        serverPlan.setAction(action);
        serverPlan.setSummary(summary);
        serverPlan.setReason("分类操作只修改 Android 本地虚拟分类数据，不修改真实文件。");
        serverPlan.setAffectedFileIds(files.stream().map(FmCloudFileIndex::getLocalFileId).toList());
        serverPlan.setParameters(parameters);
        serverPlan.setRequiresConfirmation(true);
        AgentPlanOutputValidator.ValidatedAgentPlan validated = planOutputValidator.validate(
                serverPlan, OperationAgentMapper.toCandidates(files), "ANSWER_AND_PLAN"
        );
        var persisted = persistFinalPlanExchange(
                conversationId, request, answer, principalId, principalType,
                internalDeviceId, files, validated
        );
        return AgentChatResponseVO.builder()
                .responseType("CONFIRMATION_REQUIRED")
                .route(AgentTypeEnum.CATEGORY)
                .answer(answer)
                .userMessageId(persisted.userMessageId())
                .assistantMessage(persisted.assistantMessage())
                .plan(persisted.plan())
                .files(OperationAgentMapper.toAgentFiles(files, request.getDeviceId()))
                .build();
    }

    private AgentChatResponseVO candidateResponse(
            String conversationId,
            AgentChatRequestDTO request,
            Long internalDeviceId,
            Long principalId,
            String principalType,
            List<FmCloudFileIndex> files,
            String answer
    ) {
        PersistedExchange persisted = persistFinalExchange(
                conversationId, request, answer, "TEXT", principalId,
                principalType, internalDeviceId, files, "SEARCH_RESULT"
        );
        return AgentChatResponseVO.builder()
                .responseType("FILE_LIST")
                .route(AgentTypeEnum.CATEGORY)
                .answer(answer)
                .userMessageId(persisted.userMessageId())
                .assistantMessage(persisted.assistantMessage())
                .files(OperationAgentMapper.toAgentFiles(files, request.getDeviceId()))
                .build();
    }

    private AgentChatResponseVO answerResponse(
            String conversationId,
            AgentChatRequestDTO request,
            Long internalDeviceId,
            Long principalId,
            String principalType,
            String answer
    ) {
        PersistedExchange persisted = persistFinalExchange(
                conversationId, request, answer, "TEXT", principalId,
                principalType, internalDeviceId, List.of()
        );
        return AgentChatResponseVO.builder()
                .responseType("ANSWER")
                .route(AgentTypeEnum.CATEGORY)
                .answer(answer)
                .userMessageId(persisted.userMessageId())
                .assistantMessage(persisted.assistantMessage())
                .files(List.of())
                .build();
    }

    @Override public String systemMessage() { return aiProperties.getSystemMessage("category"); }
    @Override public AgentTypeEnum getAgentType() { return AgentTypeEnum.CATEGORY; }

    private record CategoryReference(String categoryId, String categoryName, boolean createIfMissing) {}
    private record TargetResolution(
            List<FmCloudFileIndex> files,
            AgentChatResponseVO response
    ) {}
}
