package com.filemate.server.agent;

import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.dto.AgentModelOutputDTO;
import com.filemate.server.domain.dto.OperationIntentDTO;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.domain.vo.AgentChatResponseVO;
import com.filemate.server.domain.vo.AgentPlanVO;
import com.filemate.server.enums.AgentAction;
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

import java.util.List;
import java.util.Map;

/**
 * 文件操作型 Agent 抽象类。
 * <p>
 * 1. 解析用户意图（Action + Scope + Parameters）
 * 2. 搜索匹配文件
 * 3. 根据匹配结果生成操作计划（Plan）
 */
@Slf4j
public abstract class AbstractFileMutationAgent<T extends OperationIntentDTO> extends AbstractAgent {

    @Resource
    private OperationIntentParser intentParser;
    @Resource
    private FileSearchService fileSearchService;
    @Resource
    private FileSearchIntentValidator searchIntentValidator;
    @Resource
    private OperationTargetResolver targetResolver;
    @Resource
    private AgentPlanOutputValidator planOutputValidator;
    // ════════════════════════════════════════════════════════════════════
    // 【新增 2026-08-06】上一轮文件列表上下文
    // 无精确选择（selectedFileUids）时加载会话最近一次 SEARCH_RESULT 文件列表，
    // 支持"第三个/刚才那张"这类序号引用（targetItemIndex）。
    // ════════════════════════════════════════════════════════════════════
    @Resource
    private ConversationFileListContext fileListContext;

    /**
        * 处理用户请求，解析意图，搜索文件，并生成操作计划。
        *
        * @param conversationId   会话 ID
        * @param request          用户请求 DTO
        * @param internalDeviceId 内部设备 ID
        * @param deepSeekApiKey   DeepSeek API Key
        * @param principalId      主体 ID
        * @param principalType    主体类型
        * @return AgentChatResponseVO 响应对象
        */
    @Override
    public AgentChatResponseVO process(
            String conversationId,
            AgentChatRequestDTO request,
            Long internalDeviceId,
            String deepSeekApiKey,
            Long principalId,
            String principalType
    ) {
        List<String> selectedUids = request.getSelectedFileUids();
        boolean hasExactSelection = selectedUids != null && !selectedUids.isEmpty();
        if (hasExactSelection && !supportsMultipleTargets() && selectedUids.size() != 1) {
            throw new BusinessException(
                    ApiErrorCode.VALIDATION_ERROR,
                    "当前操作必须且只能选择一个文件"
            );
        }

        T intent;// 解析用户意图
        // ════════════════════════════════════════════════════════════════
        // 【新增 2026-08-06】上一轮文件列表上下文
        // 无精确选择时，加载会话最近一次 SEARCH_RESULT 文件列表并注入意图
        // 模型，使"第三个/刚才那张"这类序号引用可被解析（targetItemIndex）。
        // ════════════════════════════════════════════════════════════════
        List<ConversationFileListContext.FileRefEntry> previousFiles = List.of();
        if (hasExactSelection && !requiresModelForExactSelection()) {// 用户已经从候选列表中明确选择文件时，服务端直接按稳定 UID 解析，不再让模型选择目标。
            intent = defaultIntent();
        } else {
            previousFiles = fileListContext.loadRecentSearchResult(
                    conversationId, internalDeviceId);
            String rawIntent = invokeStructuredModel(// 调用结构化模型解析用户意图
                    conversationId, request, deepSeekApiKey, principalId, principalType,
                    previousFiles);
            try {
                intent = intentParser.parse(rawIntent, intentType()); // 解析为具体的操作意图类型
            } catch (BusinessException exception) {
                log.warn("Failed to parse {} intent: {}", getAgentType(), exception.getMessage());
                return answerResponse(
                        conversationId, request, internalDeviceId, principalId, principalType,
                        "没有正确理解操作参数，请换一种说法后重试。"
                );
            }
        }

        if (intent == null || !action().name().equalsIgnoreCase(intent.getAction())) {
            return answerResponse(
                    conversationId, request, internalDeviceId, principalId, principalType,
                    "没有识别到明确的" + operationLabel() + "请求，请补充文件和操作要求。"
            );
        }
        // 【新增 2026-08-06】序号/整批引用上一步列表时跳过全新搜索条件校验。
        if (!hasExactSelection && intent.getTargetItemIndex() == null
                && !Boolean.TRUE.equals(intent.getTargetFromPreviousList())) {
            try {
                searchIntentValidator.validateOperation(intent, supportsMultipleTargets());
            } catch (BusinessException exception) {
                return answerResponse(
                        conversationId, request, internalDeviceId, principalId, principalType,
                        "文件排序、数量或筛选范围无效，请重新说明目标文件。"
                );
            }
        }

        List<FmCloudFileIndex> targets;
        if (hasExactSelection) {
            targets = targetResolver.resolveSelected(selectedUids, internalDeviceId);
        } else if (intent.getTargetItemIndex() != null) {
            // ════════════════════════════════════════════════════════════
            // 【新增 2026-08-06】序号引用分支
            // 模型引用上一步列表中的第 N 个文件（targetItemIndex，1-based）。
            // 服务端从存储的引用中取 UID，经 resolveSelected 做可信二次校验
            // （必须属于当前设备、isPresent、可执行），绝不直接信任模型输出。
            // ════════════════════════════════════════════════════════════
            int refIndex = intent.getTargetItemIndex();
            if (previousFiles.isEmpty() || refIndex < 1 || refIndex > previousFiles.size()) {
                return answerResponse(
                        conversationId, request, internalDeviceId, principalId, principalType,
                        "没有找到可引用的上一步文件列表，请直接指定目标文件或重新查找。"
                );
            }
            String targetUid = previousFiles.get(refIndex - 1).fileUid();
            try {
                targets = targetResolver.resolveSelected(
                        List.of(targetUid), internalDeviceId);
            } catch (BusinessException exception) {
                return answerResponse(
                        conversationId, request, internalDeviceId, principalId, principalType,
                        "上一步选中的文件已失效，请重新查找或选择目标文件。"
                );
            }
        } else if (Boolean.TRUE.equals(intent.getTargetFromPreviousList())) {
            // ════════════════════════════════════════════════════════════
            // 【新增 2026-08-06】整批引用分支
            // 用户引用"上一步查找到的这些/全部文件"（targetFromPreviousList=true），
            // 服务端从上一轮列表取全部 UID 走 resolveSelected 可信二次校验。
            // 单目标操作（RENAME）不开放整批引用。
            // ════════════════════════════════════════════════════════════
            if (previousFiles.isEmpty()) {
                return answerResponse(
                        conversationId, request, internalDeviceId, principalId, principalType,
                        "没有找到可引用的上一步文件列表，请直接指定目标文件或重新查找。"
                );
            }
            if (!supportsMultipleTargets()) {
                return answerResponse(
                        conversationId, request, internalDeviceId, principalId, principalType,
                        "该操作只能针对一个文件，请从上一轮结果中指定具体目标。"
                );
            }
            List<String> targetUids = previousFiles.stream()
                    .map(ConversationFileListContext.FileRefEntry::fileUid)
                    .toList();
            try {
                targets = targetResolver.resolveSelected(targetUids, internalDeviceId);
            } catch (BusinessException exception) {
                return answerResponse(
                        conversationId, request, internalDeviceId, principalId, principalType,
                        "上一步选中的文件已失效，请重新查找或选择目标文件。"
                );
            }
        } else {
            List<FmCloudFileIndex> matchedFiles;
            try {
                matchedFiles = fileSearchService.searchForOperation(intent, internalDeviceId);
            } catch (BusinessException exception) {
                if (exception.getErrorCode() == ApiErrorCode.VALIDATION_ERROR
                        || exception.getErrorCode() == ApiErrorCode.FILE_QUERY_PLAN_INVALID
                        || exception.getErrorCode() == ApiErrorCode.FILE_QUERY_PLAN_UNSUPPORTED) {
                    return answerResponse(
                            conversationId, request, internalDeviceId, principalId, principalType,
                            "文件筛选条件无效，请重新说明文件名、类型、目录或时间范围。"
                    );
                }
                throw exception;
            }
            OperationTargetResolver.Resolution resolution = targetResolver.resolveNatural(
                    matchedFiles,
                    intent.getScope(),
                    supportsMultipleTargets()
            );
            switch (resolution.status()) {
                case NO_MATCH:
                    return answerResponse(
                            conversationId, request, internalDeviceId, principalId, principalType,
                            "没有找到匹配的文件，请调整筛选条件后重试。"
                    );
                case AMBIGUOUS:
                    return candidateResponse(
                            conversationId, request, internalDeviceId, principalId, principalType,
                            resolution.files(), "找到多个匹配文件，请先选择明确的操作目标。"
                    );
                case TOO_MANY:
                    return candidateResponse(
                            conversationId, request, internalDeviceId, principalId, principalType,
                            resolution.files(), "匹配文件超过 30 个，请缩小筛选范围后重试。"
                    );
                case NOT_EXECUTABLE:
                    return candidateResponse(
                            conversationId, request, internalDeviceId, principalId, principalType,
                            resolution.files(), "部分文件尚未同步本地 ID，请等待设备同步完成后重试。"
                    );
                case READY:
                    targets = resolution.files();
                    break;
                default:
                    throw new IllegalStateException("Unexpected target resolution");
            }
        }

        return planResponse(
                conversationId,
                request,
                internalDeviceId,
                principalId,
                principalType,
                targets,
                intent
        );
    }

    protected boolean requiresModelForExactSelection() {
        return true;
    }

    protected T defaultIntent() {
        throw new UnsupportedOperationException("This operation requires model intent");
    }

    protected abstract Class<T> intentType();

    protected abstract AgentAction action();

    protected abstract boolean supportsMultipleTargets();

    protected abstract String operationLabel();

    protected abstract Map<String, Object> parameters(T intent);

    protected abstract String summary(List<FmCloudFileIndex> files, T intent);

    protected abstract String confirmationAnswer(List<FmCloudFileIndex> files, T intent);

    private AgentChatResponseVO planResponse(
            String conversationId,
            AgentChatRequestDTO request,
            Long internalDeviceId,
            Long principalId,
            String principalType,
            List<FmCloudFileIndex> files,
            T intent
    ) {
        AgentModelOutputDTO.Plan serverPlan = new AgentModelOutputDTO.Plan();
        serverPlan.setAction(action());
        serverPlan.setSummary(summary(files, intent));
        serverPlan.setReason("根据用户请求生成，等待 Android 确认后执行。文件身份由服务端可信索引确定。");
        serverPlan.setAffectedFileIds(files.stream().map(FmCloudFileIndex::getLocalFileId).toList());
        serverPlan.setParameters(parameters(intent));
        serverPlan.setRequiresConfirmation(true);

        AgentPlanOutputValidator.ValidatedAgentPlan validatedPlan = planOutputValidator.validate(
                serverPlan,
                OperationAgentMapper.toCandidates(files),
                "ANSWER_AND_PLAN"
        );
        String answer = confirmationAnswer(files, intent);
        var persisted = persistFinalPlanExchange(
                conversationId,
                request,
                answer,
                principalId,
                principalType,
                internalDeviceId,
                files,
                validatedPlan
        );
        return AgentChatResponseVO.builder()
                .responseType("CONFIRMATION_REQUIRED")
                .route(getAgentType())
                .answer(answer)
                .userMessageId(persisted.userMessageId())
                .assistantMessage(persisted.assistantMessage())
                .activityQueryPlan(null)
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
                .route(getAgentType())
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
                .route(getAgentType())
                .answer(answer)
                .userMessageId(persisted.userMessageId())
                .assistantMessage(persisted.assistantMessage())
                .files(List.of())
                .build();
    }
}
