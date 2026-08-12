package com.filemate.server.infrastructure.ai;

import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DeepSeekClientFactoryTest {

    private final RestClient.Builder restClientBuilder = RestClient.builder();
    private final ObjectProvider<WebClient.Builder> webClientBuilderProvider = mock(ObjectProvider.class);

    @Test
    void accountUsesReusableContainerClient() {
        ObjectProvider<ChatClient> provider = chatClientProvider();
        ChatClient accountClient = mock(ChatClient.class);
        when(provider.getObject()).thenReturn(accountClient);
        DeepSeekClientFactory factory = new DeepSeekClientFactory(
                "server-key", "deepseek-v4-pro", provider,
                restClientBuilder, webClientBuilderProvider);

        ChatClient selected = factory.create("ACCOUNT", null, "deepseek-chat");

        assertSame(accountClient, selected);
        verify(provider).getObject();
    }

    @Test
    void missingAccountKeyFailsBeforeCreatingClient() {
        ObjectProvider<ChatClient> provider = chatClientProvider();
        DeepSeekClientFactory factory = new DeepSeekClientFactory(
                " ", "deepseek-v4-pro", provider,
                restClientBuilder, webClientBuilderProvider);

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> factory.create("ACCOUNT", null, "deepseek-chat")
        );

        assertEquals(ApiErrorCode.AI_PROVIDER_ERROR, exception.getErrorCode());
        verify(provider, never()).getObject();
    }

    @Test
    void guestRequiresRequestScopedKey() {
        DeepSeekClientFactory factory = new DeepSeekClientFactory(
                "server-key", "deepseek-v4-pro", chatClientProvider(),
                restClientBuilder, webClientBuilderProvider);

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> factory.create("GUEST", " ", "deepseek-chat")
        );

        assertEquals(ApiErrorCode.AI_KEY_REQUIRED, exception.getErrorCode());
    }

    @Test
    void guestClientCanBeBuiltWithoutUsingAccountBean() {
        ObjectProvider<ChatClient> provider = chatClientProvider();
        DeepSeekClientFactory factory = new DeepSeekClientFactory(
                "", "deepseek-v4-pro", provider,
                restClientBuilder, webClientBuilderProvider);

        ChatClient guestClient = factory.create("GUEST", "temporary-key", "deepseek-chat");

        assertNotNull(guestClient);
        assertEquals("deepseek-chat", factory.requestOptions("deepseek-chat").build().getModel());
        verify(provider, never()).getObject();
    }

    @SuppressWarnings("unchecked")
    private static ObjectProvider<ChatClient> chatClientProvider() {
        return mock(ObjectProvider.class);
    }
}
