package com.filemate.server.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.deepseek.DeepSeekChatModel;
import org.springframework.ai.deepseek.DeepSeekChatOptions;
import org.springframework.ai.deepseek.api.DeepSeekApi;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * 固定账号使用的 DeepSeek 客户端配置。
 *
 * <p>该 Bean 使用懒加载：未配置服务端 Key 时，访客仍可使用请求头中的临时 Key，
 * 只有固定账号真正发起 AI 请求时才会由工厂返回明确的配置错误。</p>
 */
@Configuration(proxyBeanMethods = false)
public class DeepSeekAiConfiguration {

    @Bean("accountDeepSeekChatClient")
    @Lazy
    public ChatClient accountDeepSeekChatClient(
            @Value("${spring.ai.deepseek.api-key:}") String apiKey,
            @Value("${spring.ai.deepseek.chat.model:deepseek-v4-flash}") String defaultModel,
            @Qualifier("deepSeekRestClientBuilder") RestClient.Builder restClientBuilder,
            @Qualifier("deepSeekWebClientBuilder") WebClient.Builder webClientBuilder
    ) {
        if (!StringUtils.hasText(apiKey)) {
            throw new IllegalStateException("DEEPSEEK_API_KEY must be configured for account requests");
        }

        DeepSeekApi deepSeekApi = DeepSeekApi.builder()
                .apiKey(apiKey.trim())
                .restClientBuilder(restClientBuilder)
                .webClientBuilder(webClientBuilder)
                .build();
        DeepSeekChatOptions options = DeepSeekChatOptions.builder()
                .model(defaultModel)
                .temperature(0.2)
                .maxTokens(4096)
                .build();
        DeepSeekChatModel chatModel = DeepSeekChatModel.builder()
                .deepSeekApi(deepSeekApi)
                .options(options)
                .build();
        return ChatClient.builder(chatModel).build();
    }
}
