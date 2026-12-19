package com.example.zikzak.messageservice.message;

import com.example.zikzak.messageservice.chat.ChatMembershipClient;
import com.example.zikzak.messageservice.error.MessageAccessDeniedException;
import com.example.zikzak.messageservice.error.MessageNotFoundException;
import com.example.zikzak.messageservice.event.MessageEventPublisher;
import com.example.zikzak.messageservice.event.MessageEventType;
import com.example.zikzak.messageservice.message.dto.EditMessageRequest;
import com.example.zikzak.messageservice.message.dto.SendMessageRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.access.AccessDeniedException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MessageAccessRulesTest {
    private static final String AUTH = "Bearer test";
    private static final Long CHAT = 6L, ID = 101L, OWNER = 20L, OTHER = 21L;
    private final MessageRepository repo = mock(MessageRepository.class);
    private final ChatMembershipClient membership = mock(ChatMembershipClient.class);
    private final SimpMessagingTemplate broker = mock(SimpMessagingTemplate.class);
    private final MessageEventPublisher events = mock(MessageEventPublisher.class);
    private final MessageService service = new MessageService(repo, membership, broker, events);

    private void deniedBeforeStorage(Executable action) {
        AccessDeniedException denial = new AccessDeniedException("Not a member");
        doThrow(denial).when(membership).verifyMembership(CHAT, AUTH);
        assertSame(denial, assertThrows(AccessDeniedException.class, action));
        verifyNoInteractions(repo, broker, events);
    }

    @Test
    void nonMemberCannotSend() {
        deniedBeforeStorage(() -> service.send(CHAT, OTHER, AUTH, mock(SendMessageRequest.class)));
    }

    @Test
    void nonMemberCannotReadHistory() {
        deniedBeforeStorage(() -> service.findHistory(CHAT, AUTH, 0, 10));
    }

    @Test
    void nonMemberCannotEdit() {
        deniedBeforeStorage(() -> service.edit(CHAT, ID, OTHER, AUTH, mock(EditMessageRequest.class)));
    }

    @Test
    void nonMemberCannotDelete() {
        deniedBeforeStorage(() -> service.delete(CHAT, ID, OTHER, AUTH));
    }

    private Message existingMessage() {
        Message message = new Message(CHAT, OWNER, "original");
        when(repo.findByIdAndChatId(ID, CHAT)).thenReturn(Optional.of(message));
        return message;
    }

    private EditMessageRequest editRequest() {
        EditMessageRequest request = mock(EditMessageRequest.class);
        when(request.content()).thenReturn("  updated  ");
        return request;
    }

    private void checkNoWrite() {
        verify(repo).findByIdAndChatId(ID, CHAT);
        verifyNoMoreInteractions(repo);
        verifyNoInteractions(broker, events);
    }

    @Test
    void otherMemberCannotEdit() {
        Message message = existingMessage();
        assertThrows(MessageAccessDeniedException.class,
                () -> service.edit(CHAT, ID, OTHER, AUTH, editRequest()));
        assertEquals("original", message.getContent());
        checkNoWrite();
    }

    @Test
    void otherMemberCannotDelete() {
        Message message = existingMessage();
        Object status = message.getStatus();
        assertThrows(MessageAccessDeniedException.class,
                () -> service.delete(CHAT, ID, OTHER, AUTH));
        assertEquals(status, message.getStatus());
        checkNoWrite();
    }

    @Test
    void missingMessageInThisChatCannotBeDeleted() {
        when(repo.findByIdAndChatId(ID, CHAT)).thenReturn(Optional.empty());
        assertThrows(MessageNotFoundException.class, () -> service.delete(CHAT, ID, OWNER, AUTH));
        checkNoWrite();
    }

    @Test
    void ownerCanEdit() {
        Message message = existingMessage();
        when(repo.saveAndFlush(message)).thenReturn(message);
        service.edit(CHAT, ID, OWNER, AUTH, editRequest());
        assertEquals("updated", message.getContent());
        verify(repo).saveAndFlush(message);
        verify(events).publish(MessageEventType.MESSAGE_EDITED, message);
    }

    @Test
    void ownerCanDelete() {
        Message message = existingMessage();
        when(repo.saveAndFlush(message)).thenReturn(message);
        service.delete(CHAT, ID, OWNER, AUTH);
        assertEquals("DELETED", String.valueOf(message.getStatus()));
        verify(repo).saveAndFlush(message);
        verify(events).publish(MessageEventType.MESSAGE_DELETED, message);
    }
}
