package com.example.zikzak.messageservice.config;

import com.example.zikzak.messageservice.chat.ChatMembershipClient;
import com.example.zikzak.messageservice.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ChatSubscriptionRulesTest {
    private static final String AUTH = "Bearer test";
    private final Map<String, Object> session = new HashMap<>();
    private final JwtService jwt = mock(JwtService.class);
    private final ChatMembershipClient membership = mock(ChatMembershipClient.class);
    private final MessageChannel channel = mock(MessageChannel.class);
    private final WebSocketAuthInterceptor interceptor = new WebSocketAuthInterceptor(jwt, membership);

    private Message<?> frame(StompCommand command, String header, String destination) {
        StompHeaderAccessor headers = StompHeaderAccessor.create(command);
        headers.setSessionAttributes(session);
        if (header != null) headers.setNativeHeader("Authorization", header);
        if (destination != null) {
            headers.setSubscriptionId("sub-1");
            headers.setDestination(destination);
        }
        return MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
    }

    private void connect() {
        when(jwt.isTokenValid("test")).thenReturn(true);
        when(jwt.extractUserId("test")).thenReturn(20L);
        interceptor.preSend(frame(StompCommand.CONNECT, AUTH, null), channel);
    }

    private Message<?> subscribe() {
        return interceptor.preSend(frame(StompCommand.SUBSCRIBE, null, "/topic/chats/6"), channel);
    }

    @Test
    void connectRequiresAuthorization() {
        Message<?> request = frame(StompCommand.CONNECT, null, null);
        assertThrows(IllegalArgumentException.class, () -> interceptor.preSend(request, channel));
        verifyNoInteractions(jwt, membership);
    }

    @Test
    void invalidTokenIsRejected() {
        when(jwt.isTokenValid("test")).thenReturn(false);
        Message<?> request = frame(StompCommand.CONNECT, AUTH, null);
        assertThrows(IllegalArgumentException.class, () -> interceptor.preSend(request, channel));
        verify(jwt, never()).extractUserId(anyString());
        verifyNoInteractions(membership);
    }

    @Test
    void subscriptionRequiresSessionAuthorization() {
        assertThrows(IllegalStateException.class, this::subscribe);
        verifyNoInteractions(membership);
    }

    @Test
    void memberCanSubscribeWithSessionToken() {
        connect();
        assertNotNull(subscribe());
        verify(membership).verifyMembership(6L, AUTH);
    }

    @Test
    void nonMemberIsDenied() {
        connect();
        AccessDeniedException denial = new AccessDeniedException("Not a member");
        doThrow(denial).when(membership).verifyMembership(6L, AUTH);
        assertSame(denial, assertThrows(AccessDeniedException.class, this::subscribe));
    }

    @Test
    void malformedChatIdIsRejected() {
        connect();
        Message<?> request = frame(StompCommand.SUBSCRIBE, null, "/topic/chats/invalid");
        assertThrows(IllegalArgumentException.class, () -> interceptor.preSend(request, channel));
        verifyNoInteractions(membership);
    }
}
