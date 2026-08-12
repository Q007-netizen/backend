package com.filemate.server.config;

import io.netty.channel.ChannelOption;
import io.netty.handler.timeout.ReadTimeoutHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.netty.http.client.HttpClient;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * 为 DeepSeek API 调用提供自定义超时的 HTTP 客户端 Builder。
 * <p>
 * DeepSeek 处理大 Prompt（含历史 + 候选文件 + 附件）时可能需要较长时间，
 * 默认的 Netty/Reactor 超时过短会导致 ReadTimeoutException。
 * </p>
 */
@Configuration(proxyBeanMethods = false)
public class DeepSeekHttpConfiguration {

    @Value("${spring.ai.deepseek.http.connect-timeout:30s}")
    private Duration connectTimeout;

    @Value("${spring.ai.deepseek.http.read-timeout:120s}")
    private Duration readTimeout;

    @Value("${spring.ai.deepseek.http.response-timeout:120s}")
    private Duration responseTimeout;

    /**
     * 专供 DeepSeekApi 使用的 RestClient.Builder，已配置长超时。
     */
    @Bean("deepSeekRestClientBuilder")
    public RestClient.Builder deepSeekRestClientBuilder() {
        java.net.http.HttpClient jdkClient = java.net.http.HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(jdkClient);
        factory.setReadTimeout(readTimeout);

        return RestClient.builder()
                .requestFactory(factory);
    }

    /**
     * 专供 DeepSeekApi 流式调用使用的 WebClient.Builder，已配置长超时。
     */
    @Bean("deepSeekWebClientBuilder")
    public WebClient.Builder deepSeekWebClientBuilder() {
        HttpClient httpClient = HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) connectTimeout.toMillis())
                .responseTimeout(responseTimeout)
                .doOnConnected(conn ->
                        conn.addHandlerLast(new ReadTimeoutHandler(
                                readTimeout.toSeconds(), TimeUnit.SECONDS)));

        return WebClient.builder()
                .clientConnector(new ReactorClientHttpConnector(httpClient));
    }
}