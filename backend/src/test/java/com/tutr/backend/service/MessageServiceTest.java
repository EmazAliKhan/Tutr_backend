package com.tutr.backend.service;

import com.tutr.backend.dto.chat.MessageResponse;
import com.tutr.backend.dto.chat.SendMessageRequest;
import com.tutr.backend.model.entity.ChatRoom;
import com.tutr.backend.model.entity.Message;
import com.tutr.backend.model.entity.User;
import com.tutr.backend.model.enums.Role;
import com.tutr.backend.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// ===================================== 12 TESTS ============================
@ExtendWith(MockitoExtension.class)
class MessageServiceTest {

    @Mock private MessageRepository messageRepository;
    @Mock private ChatRoomRepository chatRoomRepository;
    @Mock private UserRepository userRepository;
    @Mock private TutorProfileRepository tutorProfileRepository;
    @Mock private StudentProfileRepository studentProfileRepository;
    @Mock private SimpMessagingTemplate messagingTemplate;
    @Mock private WebSocketSessionTracker wsSessionTracker;

    @InjectMocks private MessageService messageService;

    private ChatRoom chatRoom;
    private User sender;
    private User recipient;

    @BeforeEach
    void setup() {
        chatRoom = ChatRoom.builder()
                .id(100L).roomId("shared").isActive(true)
                .studentUserId(10L).tutorUserId(20L)
                .lastMessageAt(LocalDateTime.now())
                .build();

        sender = User.builder()
                .id(10L).email("student@tutr.com").role(Role.STUDENT)
                .build();

        recipient = User.builder()
                .id(20L).email("tutor@tutr.com").role(Role.TUTOR)
                .build();
    }

    // ============================================================
    // 1. sendMessage — TEXT
    // ============================================================
    @Test
    void sendMessage_textMessage_success() {
        SendMessageRequest req = new SendMessageRequest();
        req.setChatRoomId(100L);
        req.setSenderId(10L);
        req.setRecipientId(20L);
        req.setContent("Hello");

        Message saved = Message.builder()
                .id(500L).chatRoom(chatRoom).sender(sender).recipient(recipient)
                .content("Hello").sentAt(LocalDateTime.now())
                .isRead(false).isDeletedForSender(false).isDeletedForRecipient(false)
                .build();

        when(chatRoomRepository.findById(100L)).thenReturn(Optional.of(chatRoom));
        when(userRepository.findById(10L)).thenReturn(Optional.of(sender));
        when(userRepository.findById(20L)).thenReturn(Optional.of(recipient));
        when(messageRepository.save(any(Message.class))).thenReturn(saved);
        when(wsSessionTracker.isUserOnline(20L)).thenReturn(false); // recipient offline

        lenient().when(tutorProfileRepository.findByUser(any(User.class))).thenReturn(Optional.empty());
        lenient().when(studentProfileRepository.findByUser(any(User.class))).thenReturn(Optional.empty());

        MessageResponse result = messageService.sendMessage(req);

        assertThat(result.getId()).isEqualTo(500L);
        assertThat(result.getContent()).isEqualTo("Hello");
        verify(messageRepository).save(any(Message.class));
    }

    // ============================================================
    // 2. sendMessage — inactive chat
    // ============================================================
    @Test
    void sendMessage_inactiveChat_throws() {
        chatRoom.setActive(false);
        SendMessageRequest req = new SendMessageRequest();
        req.setChatRoomId(100L);
        req.setSenderId(10L);
        req.setRecipientId(20L);

        when(chatRoomRepository.findById(100L)).thenReturn(Optional.of(chatRoom));

        assertThatThrownBy(() -> messageService.sendMessage(req))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("inactive");
    }

    // ============================================================
    // 3. sendMessage — chat not found
    // ============================================================
    @Test
    void sendMessage_chatNotFound_throws() {
        SendMessageRequest req = new SendMessageRequest();
        req.setChatRoomId(999L);

        when(chatRoomRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> messageService.sendMessage(req))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("not found");
    }

    // ============================================================
    // 4. sendMessage — AUDIO
    // ============================================================
    @Test
    void sendMessage_audioMessage_typeIsAudio() {
        SendMessageRequest req = new SendMessageRequest();
        req.setChatRoomId(100L);
        req.setSenderId(10L);
        req.setRecipientId(20L);
        req.setContent("Audio");
        req.setAudioUrl("/audio/a.aac");
        req.setAudioDuration(5);

        Message saved = Message.builder()
                .id(501L).chatRoom(chatRoom).sender(sender).recipient(recipient)
                .content("Audio").sentAt(LocalDateTime.now())
                .isRead(false).isDeletedForSender(false).isDeletedForRecipient(false)
                .build();

        when(chatRoomRepository.findById(100L)).thenReturn(Optional.of(chatRoom));
        when(userRepository.findById(10L)).thenReturn(Optional.of(sender));
        when(userRepository.findById(20L)).thenReturn(Optional.of(recipient));
        when(messageRepository.save(any(Message.class))).thenReturn(saved);
        when(wsSessionTracker.isUserOnline(20L)).thenReturn(false);

        lenient().when(tutorProfileRepository.findByUser(any(User.class))).thenReturn(Optional.empty());
        lenient().when(studentProfileRepository.findByUser(any(User.class))).thenReturn(Optional.empty());

        messageService.sendMessage(req);

        verify(messageRepository).save(argThat(m -> m.getMessageType().name().equals("AUDIO")));
    }

    // ============================================================
    // 5. markAsRead
    // ============================================================
    @Test
    void markAsRead_updatesFlags() {
        Message m = Message.builder()
                .id(500L).chatRoom(chatRoom).sender(sender).recipient(recipient)
                .content("x").sentAt(LocalDateTime.now())
                .isRead(false)
                .build();

        when(messageRepository.findById(500L)).thenReturn(Optional.of(m));

        messageService.markAsRead(500L);

        assertThat(m.isRead()).isTrue();
        assertThat(m.getReadAt()).isNotNull();
        verify(messageRepository).save(m);
    }

    // ============================================================
    // 6. deleteMessageForUser — sender side
    // ============================================================
    @Test
    void deleteMessageForUser_senderSide() {
        Message m = Message.builder()
                .id(500L).chatRoom(chatRoom).sender(sender).recipient(recipient)
                .content("x").build();

        when(messageRepository.findById(500L)).thenReturn(Optional.of(m));

        messageService.deleteMessageForUser(500L, 10L);

        verify(messageRepository).deleteForSender(500L);
        verify(messageRepository, never()).deleteForRecipient(anyLong());
    }

    // ============================================================
    // 7. markAllAsRead — calls repo + sends WS read-receipt to OTHER user
    // ============================================================
    @Test
    void markAllAsRead_callsRepoAndNotifiesOtherUser() {
        when(chatRoomRepository.findById(100L)).thenReturn(Optional.of(chatRoom));

        messageService.markAllAsRead(100L, 20L); // tutor reads → student must be notified

        verify(messageRepository).markAllAsRead(100L, 20L);
        verify(messagingTemplate).convertAndSendToUser(
                eq("10"),                  // other user = student
                eq("/queue/read-receipts"),
                argThat((Map<String, Object> m) ->
                        Long.valueOf(100L).equals(m.get("roomId")) &&
                                Long.valueOf(20L).equals(m.get("readBy")))
        );
    }

    // ============================================================
    // 8. markAllAsRead — WS failure must NOT fail the DB update
    // ============================================================
    @Test
    void markAllAsRead_wsFailure_doesNotRollBackDb() {
        when(chatRoomRepository.findById(100L)).thenReturn(Optional.of(chatRoom));
        doThrow(new RuntimeException("WS down"))
                .when(messagingTemplate).convertAndSendToUser(anyString(), anyString(), any());

        // Should not throw
        messageService.markAllAsRead(100L, 20L);

        verify(messageRepository).markAllAsRead(100L, 20L);
    }

    // ============================================================
    // 9. sendMessage — recipient ONLINE → delivered flag is set + sender notified
    // ============================================================
    @Test
    void sendMessage_recipientOnline_marksDeliveredAndNotifiesSender() {
        SendMessageRequest req = new SendMessageRequest();
        req.setChatRoomId(100L);
        req.setSenderId(10L);
        req.setRecipientId(20L);
        req.setContent("Hi");

        Message saved = Message.builder()
                .id(502L).chatRoom(chatRoom).sender(sender).recipient(recipient)
                .content("Hi").sentAt(LocalDateTime.now())
                .isRead(false).isDeletedForSender(false).isDeletedForRecipient(false)
                .build();

        when(chatRoomRepository.findById(100L)).thenReturn(Optional.of(chatRoom));
        when(userRepository.findById(10L)).thenReturn(Optional.of(sender));
        when(userRepository.findById(20L)).thenReturn(Optional.of(recipient));
        when(messageRepository.save(any(Message.class))).thenReturn(saved);
        when(wsSessionTracker.isUserOnline(20L)).thenReturn(true); // recipient online

        lenient().when(tutorProfileRepository.findByUser(any(User.class))).thenReturn(Optional.empty());
        lenient().when(studentProfileRepository.findByUser(any(User.class))).thenReturn(Optional.empty());

        messageService.sendMessage(req);

        // Delivered flag set
        ArgumentCaptor<Message> captor = ArgumentCaptor.forClass(Message.class);
        verify(messageRepository, atLeastOnce()).save(captor.capture());
        assertThat(captor.getAllValues())
                .anyMatch(m -> m.isDelivered() && m.getDeliveredAt() != null);

        // Sender notified
        verify(messagingTemplate).convertAndSendToUser(
                eq("10"),
                eq("/queue/delivery-receipts"),
                any()
        );
    }

    // ============================================================
    // 10. getMessages — reload path returns isRead = true when DB has it
    //     (regression test for the blue-tick-on-reload bug)
    // ============================================================
    @Test
    void getMessages_readMessage_isReturnedWithIsReadTrue() {
        Message readMessage = Message.builder()
                .id(600L).chatRoom(chatRoom).sender(sender).recipient(recipient)
                .content("Read me").sentAt(LocalDateTime.now())
                .isRead(true).delivered(true)
                .isDeletedForSender(false).isDeletedForRecipient(false)
                .build();

        when(chatRoomRepository.findById(100L)).thenReturn(Optional.of(chatRoom));
        when(messageRepository.findMessagesForUser(
                eq(chatRoom), eq(10L), any(PageRequest.class)))
                .thenReturn(List.of(readMessage));

        lenient().when(tutorProfileRepository.findByUser(any(User.class))).thenReturn(Optional.empty());
        lenient().when(studentProfileRepository.findByUser(any(User.class))).thenReturn(Optional.empty());

        List<MessageResponse> result = messageService.getMessages(100L, 10L, 0, 50);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).isRead()).isTrue();
        assertThat(result.get(0).isDelivered()).isTrue();
    }

    // ============================================================
    // 11. getMessages — unread message returns isRead = false
    // ============================================================
    @Test
    void getMessages_unreadMessage_isReturnedWithIsReadFalse() {
        Message unread = Message.builder()
                .id(601L).chatRoom(chatRoom).sender(sender).recipient(recipient)
                .content("Unread").sentAt(LocalDateTime.now())
                .isRead(false).delivered(true)
                .isDeletedForSender(false).isDeletedForRecipient(false)
                .build();

        when(chatRoomRepository.findById(100L)).thenReturn(Optional.of(chatRoom));
        when(messageRepository.findMessagesForUser(
                eq(chatRoom), eq(10L), any(PageRequest.class)))
                .thenReturn(List.of(unread));

        lenient().when(tutorProfileRepository.findByUser(any(User.class))).thenReturn(Optional.empty());
        lenient().when(studentProfileRepository.findByUser(any(User.class))).thenReturn(Optional.empty());

        List<MessageResponse> result = messageService.getMessages(100L, 10L, 0, 50);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).isRead()).isFalse();
        assertThat(result.get(0).isDelivered()).isTrue();
    }

    // ============================================================
    // 12. deleteMessageForUser — recipient side
    // ============================================================
    @Test
    void deleteMessageForUser_recipientSide() {
        Message m = Message.builder()
                .id(500L).chatRoom(chatRoom).sender(sender).recipient(recipient)
                .content("x").build();

        when(messageRepository.findById(500L)).thenReturn(Optional.of(m));

        messageService.deleteMessageForUser(500L, 20L); // recipient deleting

        verify(messageRepository).deleteForRecipient(500L);
        verify(messageRepository, never()).deleteForSender(anyLong());
    }
}