package com.filemate.server.service.impl;

import com.filemate.server.domain.dto.ActivityQueryPlanModelDTO;
import com.filemate.server.domain.dto.FileQueryPlanRequestDTO;
import com.filemate.server.domain.vo.ActivityQueryPlanVO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.support.agent.ActivityQueryPlanCache;
import com.filemate.server.support.agent.ActivityQueryPlanOutputParser;
import com.filemate.server.support.agent.ActivityQueryPlanPromptBuilder;
import com.filemate.server.support.agent.ActivityQueryPlanValidator;
import com.filemate.server.infrastructure.ai.DeepSeekClientFactory;
import com.filemate.server.service.IAgentActivityQueryPlannerService;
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

@Service
public class AgentActivityQueryPlannerServiceImpl implements IAgentActivityQueryPlannerService {

    private final DeepSeekClientFactory clientFactory;
    private final ActivityQueryPlanPromptBuilder promptBuilder;
    private final ActivityQueryPlanValidator validator;
    private final ActivityQueryPlanCache cache;
    private final ActivityQueryPlanOutputParser outputParser;
    private final Executor agentTaskExecutor;
    private final long timeoutSeconds;

    public AgentActivityQueryPlannerServiceImpl(
            DeepSeekClientFactory clientFactory,
            ActivityQueryPlanPromptBuilder promptBuilder,
            ActivityQueryPlanValidator validator,
            ActivityQueryPlanCache cache,
            ActivityQueryPlanOutputParser outputParser,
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
    public ActivityQueryPlanVO createPlan(
            FileQueryPlanRequestDTO request,
            String deepSeekApiKey,
            Long principalId,
            String principalType
    ) {
        validator.validateRequest(request);
        return cache.getOrCreate(
                principalId,
                principalType,
                request.getClientRequestId(),
                request.getContent(),
                () -> generatePlan(request, deepSeekApiKey, principalType)
        );
    }

    private ActivityQueryPlanVO generatePlan(
            FileQueryPlanRequestDTO request,
            String deepSeekApiKey,
            String principalType
    ) {
        ActivityQueryPlanPromptBuilder.QueryPlannerPrompt prompt = promptBuilder.build(request);
        CompletableFuture<String> modelCall = CompletableFuture.supplyAsync(
                () -> callModel(principalType, deepSeekApiKey, prompt),
                agentTaskExecutor
        );
        try {
            String rawOutput = modelCall.get(timeoutSeconds, TimeUnit.SECONDS);
            ActivityQueryPlanModelDTO model = outputParser.parse(rawOutput);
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
            ActivityQueryPlanPromptBuilder.QueryPlannerPrompt prompt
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
