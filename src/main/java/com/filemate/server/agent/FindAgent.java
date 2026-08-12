package com.filemate.server.agent;

import com.filemate.server.config.AIProperties;
import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.dto.FileSearchParams;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.domain.vo.AgentChatResponseVO;
import com.filemate.server.domain.vo.AgentFileVO;
import com.filemate.server.enums.AgentTypeEnum;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.support.agent.FileSearchIntentValidator;
import com.filemate.server.support.agent.FileSearchService;
import com.filemate.server.support.agent.OperationIntentParser;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/** Converts a structured FIND intent into a trusted cloud-index query. */
@Slf4j
@Component
public class FindAgent extends AbstractAgent {

    @Resource private AIProperties aiProperties;
    @Resource private FileSearchService fileSearchService;
    @Resource private OperationIntentParser intentParser;
    @Resource private FileSearchIntentValidator intentValidator;

    @Override
    public AgentChatResponseVO process(
            String conversationId,
            AgentChatRequestDTO request,
            Long internalDeviceId,
            String deepSeekApiKey,
            Long principalId,
            String principalType
    ) {
        String rawIntent = invokeStructuredModel(
                conversationId, request, deepSeekApiKey, principalId, principalType);
        FileSearchParams params;
        try {
            params = intentParser.parse(rawIntent, FileSearchParams.class);
            intentValidator.validateFind(params);
        } catch (BusinessException exception) {
            log.warn("Failed to parse FIND intent: {}", exception.getMessage());
            return fallbackResponse(
                    conversationId, request, internalDeviceId, principalId, principalType,
                    "没有正确理解搜索条件，请换一种说法，例如“查找最近的三张图片”。"
            );
        }

        if (!"SEARCH".equalsIgnoreCase(params.getAction())) {
            return fallbackResponse(
                    conversationId, request, internalDeviceId, principalId, principalType,
                    "没有识别到明确的文件搜索条件，请说明文件名、类型、时间或数量。"
            );
        }

        List<FmCloudFileIndex> files;
        try {
            files = fileSearchService.searchForFind(params, internalDeviceId);
        } catch (BusinessException exception) {
            if (exception.getErrorCode() == ApiErrorCode.VALIDATION_ERROR
                    || exception.getErrorCode() == ApiErrorCode.FILE_QUERY_PLAN_INVALID
                    || exception.getErrorCode() == ApiErrorCode.FILE_QUERY_PLAN_UNSUPPORTED) {
                log.warn("Invalid FIND search parameters: {}", exception.getMessage());
                return fallbackResponse(
                        conversationId, request, internalDeviceId, principalId, principalType,
                        "文件筛选、排序或数量条件无效，请重新说明搜索要求。"
                );
            }
            throw exception;
        }

        List<AgentFileVO> agentFiles = files.stream()
                .map(file -> AgentFileVO.builder()
                        .fileUid(file.getFileUid())
                        .deviceId(request.getDeviceId())
                        .localFileId(file.getLocalFileId())
                        .displayName(file.getDisplayName())
                        .extension(file.getExtension())
                        .category(file.getCategory())
                        .sizeBytes(file.getSizeBytes())
                        .modifiedAtMillis(file.getModifiedAtMillis())
                        .parentDisplayName(file.getParentDisplayName())
                        .build())
                .toList();
        String answer = "找到 " + agentFiles.size() + " 个匹配文件";
        PersistedExchange persisted = persistFinalExchange(
                conversationId, request, answer, "TEXT", principalId,
                principalType, internalDeviceId, files
        );
        return AgentChatResponseVO.builder()
                .responseType("FILE_LIST")
                .route(AgentTypeEnum.FIND)
                .answer(answer)
                .userMessageId(persisted.userMessageId())
                .assistantMessage(persisted.assistantMessage())
                .files(agentFiles)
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
                .route(AgentTypeEnum.FIND)
                .answer(answer)
                .userMessageId(persisted.userMessageId())
                .assistantMessage(persisted.assistantMessage())
                .files(List.of())
                .build();
    }

    @Override
    public String systemMessage() {
        return aiProperties.getSystemMessage("find");
    }

    @Override
    public AgentTypeEnum getAgentType() {
        return AgentTypeEnum.FIND;
    }
}
