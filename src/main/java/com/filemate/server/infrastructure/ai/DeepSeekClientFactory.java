package com.filemate.server.infrastructure.ai;

import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.deepseek.DeepSeekChatModel;
import org.springframework.ai.deepseek.DeepSeekChatOptions;
import org.springframework.ai.deepseek.api.DeepSeekApi;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * 创建 DeepSeek 聊天客户端。
 */
@Component
public class DeepSeekClientFactory {

    private final String serverApiKey;
    private final String defaultModel;
    private final ObjectProvider<ChatClient> accountChatClientProvider;
    private final RestClient.Builder restClientBuilder;
    private final ObjectProvider<WebClient.Builder> webClientBuilderProvider;

    public DeepSeekClientFactory(
            @Value("${spring.ai.deepseek.api-key:}") String serverApiKey,
            @Value("${spring.ai.deepseek.chat.model:deepseek-v4-flash}") String defaultModel,
            @Qualifier("accountDeepSeekChatClient")
            ObjectProvider<ChatClient> accountChatClientProvider,
            @Qualifier("deepSeekRestClientBuilder")
            RestClient.Builder restClientBuilder,
            @Qualifier("deepSeekWebClientBuilder")
            ObjectProvider<WebClient.Builder> webClientBuilderProvider
    ) {
        this.serverApiKey = serverApiKey;
        this.defaultModel = defaultModel;
        this.accountChatClientProvider = accountChatClientProvider;
        this.restClientBuilder = restClientBuilder;
        this.webClientBuilderProvider = webClientBuilderProvider;
    }

    public ChatClient create(String principalType, String userApiKey, String model) {
        if ("ACCOUNT".equals(principalType)) {
            if (!StringUtils.hasText(serverApiKey)) {
                throw new BusinessException(ApiErrorCode.AI_PROVIDER_ERROR, "服务端 DeepSeek Key 尚未配置");
            }
            // 固定账号复用容器中的单例客户端，避免每次请求重复创建 HTTP 客户端。
            return accountChatClientProvider.getObject();
        }

        if (!StringUtils.hasText(userApiKey)) {
            throw new BusinessException(ApiErrorCode.AI_KEY_REQUIRED);
        }

        DeepSeekApi.Builder apiBuilder = DeepSeekApi.builder()
                // 访客 Key 只用于构造本次请求的客户端，不写日志、不进入数据库。
                .apiKey(userApiKey.trim())
                .restClientBuilder(restClientBuilder);
        WebClient.Builder wcb = webClientBuilderProvider.getIfAvailable();
        if (wcb != null) {
            apiBuilder.webClientBuilder(wcb);
        }
        DeepSeekApi api = apiBuilder.build();
        DeepSeekChatModel chatModel = DeepSeekChatModel.builder()
                .deepSeekApi(api)
                .options(requestOptions(model).build())
                .build();
        return ChatClient.builder(chatModel).build();
    }

    /**
     * 每次调用显式携带模型参数，保证复用的固定账号客户端仍遵循对话选择的模型。
     */
    public DeepSeekChatOptions.Builder requestOptions(String model) {
        String selectedModel = StringUtils.hasText(model) ? model.trim() : defaultModel;
        return DeepSeekChatOptions.builder()
                .model(selectedModel)
                .temperature(0.2)
                .maxTokens(4096);
    }

    /**
     * 第一阶段只输出小型查询 JSON，使用更低温度和更小 Token 上限。
     */
    public DeepSeekChatOptions.Builder queryPlannerOptions() {
        return DeepSeekChatOptions.builder()
                .model(defaultModel)
                .temperature(0.1)
                .maxTokens(300);
    }
}
