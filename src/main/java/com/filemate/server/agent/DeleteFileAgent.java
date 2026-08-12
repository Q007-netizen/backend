package com.filemate.server.agent;

import com.filemate.server.config.AIProperties;
import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.dto.AgentModelOutputDTO;
import com.filemate.server.domain.dto.DeleteFileIntentDTO;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.domain.vo.AgentChatResponseVO;
import com.filemate.server.domain.vo.AgentPlanVO;
import com.filemate.server.enums.AgentAction;
import com.filemate.server.enums.AgentTypeEnum;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.support.agent.AgentPlanOutputValidator;
import com.filemate.server.support.agent.ConversationFileListContext;
import com.filemate.server.support.agent.OperationAgentMapper;
import com.filemate.server.support.agent.OperationIntentParser;
import com.filemate.server.support.agent.OperationTargetResolver;
import com.filemate.server.support.agent.FileSearchService;
import com.filemate.server.support.agent.FileSearchIntentValidator;
import com.filemate.server.support.agent.FileSearchSemanticNormalizer;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 将删除文件请求收敛为等待 Android 确认的 MOVE_TO_TRASH 计划。
 */
@Slf4j
@Component
public class DeleteFileAgent extends AbstractAgent {

    @Resource
    private AIProperties aiProperties;
    @Resource
    private OperationIntentParser intentParser;
    @Resource
    private FileSearchService fileSearchService;
    @Resource
    private FileSearchIntentValidator searchIntentValidator;
    @Resource
    private FileSearchSemanticNormalizer searchSemanticNormalizer;
    @Resource
    private OperationTargetResolver targetResolver;
    @Resource
    private AgentPlanOutputValidator planOutputValidator;
    // ════════════════════════════════════════════════════════════════════
    // 【新增 2026-08-06】上一轮文件列表上下文
    // 无精确选择时加载会话最近一次 SEARCH_RESULT 文件列表，支持
    // "第 N 个/刚才那个"（targetItemIndex）与"这些/全部"（targetFromPreviousList）
    // 跨轮引用，避免重新全量搜索。
    // ════════════════════════════════════════════════════════════════════
    @Resource
    private ConversationFileListContext fileListContext;

    @Override
    public AgentChatResponseVO process(String conversationId,
                                       AgentChatRequestDTO request,
                                       Long internalDeviceId,
                                       String deepSeekApiKey,
                                       Long principalId,
                                       String principalType) {
        // 用户已经从候选列表中明确选择文件时，服务端直接按稳定 UID 解析，不再让模型选择目标。
        if (request.getSelectedFileUids() != null
                && !request.getSelectedFileUids().isEmpty()) {
            List<FmCloudFileIndex> selectedFiles = targetResolver.resolveSelected(
                    request.getSelectedFileUids(),
                    internalDeviceId
            );
            return planResponse(
                    conversationId,
                    request,
                    internalDeviceId,
                    principalId,
                    principalType,
                    selectedFiles
            );
        }

        // ① 加载上一轮 SEARCH_RESULT 文件列表，支持"第 N 个/这些全部"跨轮引用。
        List<ConversationFileListContext.FileRefEntry> previousFiles =
                fileListContext.loadRecentSearchResult(conversationId, internalDeviceId);

        // ② 调 LLM 提取删除目标的搜索参数，注入上一轮文件列表；与 FIND 保持相同的专业智能体调用方式。
        String rawIntent = invokeStructuredModel(
                conversationId, request, deepSeekApiKey, principalId, principalType, previousFiles);

        // ③ 清理并严格解析模型输出；额外字段会被拒绝，模型不能注入文件 ID、路径或 URI。
        DeleteFileIntentDTO intent;
        try {
            intent = intentParser.parse(rawIntent, DeleteFileIntentDTO.class);
        } catch (BusinessException exception) {
            log.warn("解析 LLM 删除文件参数失败: {}", exception.getMessage());
            return fallbackResponse(
                    conversationId,
                    request,
                    internalDeviceId,
                    principalId,
                    principalType,
                    "没有正确理解要移入回收站的文件，请补充文件名、类型或时间范围。"
            );
        }

        if (!AgentAction.MOVE_TO_TRASH.name().equalsIgnoreCase(intent.getAction())) {
            return fallbackResponse(
                    conversationId,
                    request,
                    internalDeviceId,
                    principalId,
                    principalType,
                    "没有识别到明确的删除文件请求，请说明要移入回收站的文件。"
            );
        }
        // 引用上一轮文件列表时跳过全新搜索条件校验。
        if (intent.getTargetItemIndex() == null
                && !Boolean.TRUE.equals(intent.getTargetFromPreviousList())) {
            try {
                searchSemanticNormalizer.normalize(intent, request);
                searchIntentValidator.validateOperation(intent, true);
            } catch (BusinessException exception) {
                return fallbackResponse(
                        conversationId, request, internalDeviceId, principalId, principalType,
                        "文件排序、数量或筛选范围无效，请重新说明要删除的文件。"
                );
            }
        }

        // ④ 解析目标：先处理上一轮列表引用（单个序号/整批），再回退到全新搜索。
        if (intent.getTargetItemIndex() != null) {
            int refIndex = intent.getTargetItemIndex();
            if (previousFiles.isEmpty() || refIndex < 1 || refIndex > previousFiles.size()) {
                return fallbackResponse(
                        conversationId, request, internalDeviceId, principalId, principalType,
                        "没有找到可引用的上一步文件列表，请直接指定目标文件或重新查找。"
                );
            }
            String targetUid = previousFiles.get(refIndex - 1).fileUid();
            try {
                List<FmCloudFileIndex> target = targetResolver.resolveSelected(
                        List.of(targetUid), internalDeviceId);
                return planResponse(conversationId, request, internalDeviceId, principalId,
                        principalType, target);
            } catch (BusinessException exception) {
                return fallbackResponse(
                        conversationId, request, internalDeviceId, principalId, principalType,
                        "上一步选中的文件已失效，请重新查找或选择目标文件。"
                );
            }
        }
        if (Boolean.TRUE.equals(intent.getTargetFromPreviousList())) {
            if (previousFiles.isEmpty()) {
                return fallbackResponse(
                        conversationId, request, internalDeviceId, principalId, principalType,
                        "没有找到可引用的上一步文件列表，请直接指定目标文件或重新查找。"
                );
            }
            List<String> targetUids = previousFiles.stream()
                    .map(ConversationFileListContext.FileRefEntry::fileUid)
                    .toList();
            try {
                List<FmCloudFileIndex> target = targetResolver.resolveSelected(
                        targetUids, internalDeviceId);
                return planResponse(conversationId, request, internalDeviceId, principalId,
                        principalType, target);
            } catch (BusinessException exception) {
                return fallbackResponse(
                        conversationId, request, internalDeviceId, principalId, principalType,
                        "上一步选中的文件已失效，请重新查找或选择目标文件。"
                );
            }
        }

        // ⑤ 服务端使用可信设备索引搜索目标文件。
        List<FmCloudFileIndex> matchedFiles;
        try {
            matchedFiles = fileSearchService.searchForOperation(
                    intent, internalDeviceId, request.getTimezone());
        } catch (BusinessException exception) {
            if (exception.getErrorCode() == ApiErrorCode.VALIDATION_ERROR
                    || exception.getErrorCode() == ApiErrorCode.FILE_QUERY_PLAN_INVALID
                    || exception.getErrorCode() == ApiErrorCode.FILE_QUERY_PLAN_UNSUPPORTED) {
                log.warn("模型生成的删除文件筛选参数无效: {}", exception.getMessage());
                return fallbackResponse(
                        conversationId,
                        request,
                        internalDeviceId,
                        principalId,
                        principalType,
                        "没有正确理解文件筛选条件，请重新说明文件名称、类型或时间范围。"
                );
            }
            throw exception;
        }

        OperationTargetResolver.Resolution resolution =
                targetResolver.resolveNatural(matchedFiles, intent.getScope(), true);
        return switch (resolution.status()) {
            case NO_MATCH -> fallbackResponse(
                    conversationId,
                    request,
                    internalDeviceId,
                    principalId,
                    principalType,
                    "没有找到匹配的文件，请换一个文件名或筛选条件。"
            );
            case AMBIGUOUS -> candidateResponse(
                    conversationId,
                    request,
                    internalDeviceId,
                    principalId,
                    principalType,
                    resolution.files(),
                    "找到 " + resolution.files().size() + " 个匹配文件，请选择要移入回收站的文件。"
            );
            case TOO_MANY -> candidateResponse(
                    conversationId,
                    request,
                    internalDeviceId,
                    principalId,
                    principalType,
                    resolution.files(),
                    "匹配文件超过 30 个，请缩小文件名、类型或时间范围后再试。"
            );
            case NOT_EXECUTABLE -> candidateResponse(
                    conversationId,
                    request,
                    internalDeviceId,
                    principalId,
                    principalType,
                    resolution.files(),
                    "匹配文件尚未具备可执行的本地索引，请等待设备同步完成后再试。"
            );
            case READY -> planResponse(
                    conversationId,
                    request,
                    internalDeviceId,
                    principalId,
                    principalType,
                    resolution.files()
            );
        };
    }

    private AgentChatResponseVO planResponse(
            String conversationId,
            AgentChatRequestDTO request,
            Long internalDeviceId,
            Long principalId,
            String principalType,
            List<FmCloudFileIndex> files
    ) {
        var candidates = OperationAgentMapper.toCandidates(files);
        AgentModelOutputDTO.Plan serverPlan = new AgentModelOutputDTO.Plan();
        serverPlan.setAction(AgentAction.MOVE_TO_TRASH);
        serverPlan.setSummary(files.size() == 1
                ? "将“" + files.get(0).getDisplayName() + "”移入安全回收站"
                : "将 " + files.size() + " 个文件移入安全回收站");
        serverPlan.setReason("根据用户的删除文件请求生成，等待 Android 端确认后执行。");
        serverPlan.setAffectedFileIds(files.stream()
                .map(FmCloudFileIndex::getLocalFileId)
                .toList());
        serverPlan.setParameters(Map.of());
        serverPlan.setRequiresConfirmation(true);

        AgentPlanOutputValidator.ValidatedAgentPlan validatedPlan =
                planOutputValidator.validate(serverPlan, candidates, "ANSWER_AND_PLAN");
        String answer = files.size() == 1
                ? "已找到目标文件，确认后会将它移入安全回收站。"
                : "已找到 " + files.size() + " 个目标文件，确认后会将它们移入安全回收站。";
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
                .route(AgentTypeEnum.DELETE_FILE)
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
                .route(AgentTypeEnum.DELETE_FILE)
                .answer(answer)
                .userMessageId(persisted.userMessageId())
                .assistantMessage(persisted.assistantMessage())
                .plan(null)
                .files(OperationAgentMapper.toAgentFiles(files, request.getDeviceId()))
                .build();
    }

    private AgentChatResponseVO fallbackResponse(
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
                .route(AgentTypeEnum.DELETE_FILE)
                .answer(answer)
                .userMessageId(persisted.userMessageId())
                .assistantMessage(persisted.assistantMessage())
                .plan(null)
                .files(List.of())
                .build();
    }

    @Override
    public String systemMessage() {
        return aiProperties.getSystemMessage("delete-file");
    }

    @Override
    public AgentTypeEnum getAgentType() {
        return AgentTypeEnum.DELETE_FILE;
    }
}
