package com.filemate.server.service.impl;

import com.filemate.server.domain.dto.FileQueryPlanModelDTO;
import com.filemate.server.domain.dto.FileQueryPlanRequestDTO;
import com.filemate.server.domain.vo.FileQueryPlanVO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.service.DeepSeekClientFactory;
import com.filemate.server.service.FileQueryPlanCache;
import com.filemate.server.service.FileQueryPlanOutputParser;
import com.filemate.server.service.FileQueryPlanPromptBuilder;
import com.filemate.server.service.FileQueryPlanValidator;
import com.filemate.server.service.IAgentFileQueryPlannerService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 第一阶段文件查询规划服务。该服务不依赖 Mapper，确保不会创建 fm_message。
 */
@Service
public class AgentFileQueryPlannerServiceImpl implements IAgentFileQueryPlannerService {

    private final DeepSeekClientFactory clientFactory;
    private final FileQueryPlanPromptBuilder promptBuilder;
    private final FileQueryPlanValidator validator;
    private final FileQueryPlanCache cache;
    private final FileQueryPlanOutputParser outputParser;
    private final Executor agentTaskExecutor;
    private final long timeoutSeconds;

    public AgentFileQueryPlannerServiceImpl(
            DeepSeekClientFactory clientFactory,
            FileQueryPlanPromptBuilder promptBuilder,
            FileQueryPlanValidator validator,
            FileQueryPlanCache cache,
            FileQueryPlanOutputParser outputParser,
            @Qualifier("agentTaskExecutor") Executor agentTaskExecutor,
            @Value("${filemate.agent.query-planner-timeout-seconds:20}") long timeoutSeconds
    ) {
        this.clientFactory = clientFactory;
        this.promptBuilder = promptBuilder;
        this.validator = validator;
        this.cache = cache;
        this.outputParser = outputParser;
        this.agentTaskExecutor = agentTaskExecutor;
        this.timeoutSeconds = Math.max(1, timeoutSeconds);
    }

    @Override
    public FileQueryPlanVO createPlan(
            FileQueryPlanRequestDTO request,
            String deepSeekApiKey,
            Long principalId,
            String principalType
    ) {
        validator.validateRequest(request);//验证请求
        return cache.getOrCreate(
                principalId,
                principalType,
                request.getClientRequestId(),
                request.getContent(),
                () -> generatePlan(request, deepSeekApiKey, principalType)
        );
    }

    private FileQueryPlanVO generatePlan(
            FileQueryPlanRequestDTO request,
            String deepSeekApiKey,
            String principalType
    ) {
        FileQueryPlanPromptBuilder.QueryPlannerPrompt prompt = promptBuilder.build(request);
        CompletableFuture<String> modelCall = CompletableFuture.supplyAsync(
                () -> callModel(principalType, deepSeekApiKey, prompt),
                agentTaskExecutor
        );

        try {
            String rawOutput = modelCall.get(timeoutSeconds, TimeUnit.SECONDS);
            FileQueryPlanModelDTO model = outputParser.parse(rawOutput);
            return validator.validateAndNormalize(UUID.randomUUID().toString(), model);
        } catch (TimeoutException exception) {
            modelCall.cancel(true);
            throw new BusinessException(ApiErrorCode.AI_QUERY_PLANNER_TIMEOUT);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ApiErrorCode.AI_QUERY_PLANNER_TIMEOUT);
        } catch (ExecutionException exception) {
            if (exception.getCause() instanceof BusinessException businessException) {
                throw businessException;
            }
            throw new BusinessException(ApiErrorCode.AI_PROVIDER_ERROR);
        }
    }

    private String callModel(
            String principalType,
            String deepSeekApiKey,
            FileQueryPlanPromptBuilder.QueryPlannerPrompt prompt
    ) {
        ChatClient client = clientFactory.create(principalType, deepSeekApiKey, null);
        String content = client.prompt()
                .options(clientFactory.queryPlannerOptions())
                .system(prompt.system())
                .user(prompt.user())
                .call()
                .content();
        if (content == null || content.isBlank()) {
            throw new BusinessException(ApiErrorCode.AI_QUERY_PLANNER_OUTPUT_INVALID);
        }
        return content.trim();
    }

}
