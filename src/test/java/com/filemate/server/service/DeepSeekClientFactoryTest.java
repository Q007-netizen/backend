package com.filemate.server.service;

import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DeepSeekClientFactoryTest {

    @Test
    void accountUsesReusableContainerClient() {
        ObjectProvider<ChatClient> provider = provider();
        ChatClient accountClient = mock(ChatClient.class);
        when(provider.getObject()).thenReturn(accountClient);
        DeepSeekClientFactory factory = new DeepSeekClientFactory(
                "server-key", "deepseek-v4-pro", provider);

        ChatClient selected = factory.create("ACCOUNT", null, "deepseek-chat");

        assertSame(accountClient, selected);
        verify(provider).getObject();
    }

    @Test
    void missingAccountKeyFailsBeforeCreatingClient() {
        ObjectProvider<ChatClient> provider = provider();
        DeepSeekClientFactory factory = new DeepSeekClientFactory(
                " ", "deepseek-v4-pro", provider);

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
                "server-key", "deepseek-v4-pro", provider());

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> factory.create("GUEST", " ", "deepseek-chat")
        );

        assertEquals(ApiErrorCode.AI_KEY_REQUIRED, exception.getErrorCode());
    }

    @Test
    void guestClientCanBeBuiltWithoutUsingAccountBean() {
        ObjectProvider<ChatClient> provider = provider();
        DeepSeekClientFactory factory = new DeepSeekClientFactory(
                "", "deepseek-v4-pro", provider);

        ChatClient guestClient = factory.create("GUEST", "temporary-key", "deepseek-chat");

        assertNotNull(guestClient);
        assertEquals("deepseek-chat", factory.requestOptions("deepseek-chat").build().getModel());
        verify(provider, never()).getObject();
    }

    @SuppressWarnings("unchecked")
    private static ObjectProvider<ChatClient> provider() {
        return mock(ObjectProvider.class);
    }
}
