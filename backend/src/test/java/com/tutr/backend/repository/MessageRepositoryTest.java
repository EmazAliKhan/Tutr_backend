package com.tutr.backend.repository;

import com.tutr.backend.model.entity.*;
import com.tutr.backend.model.enums.MessageType;
import com.tutr.backend.model.enums.Role;
import com.tutr.backend.model.enums.AccountStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// ===================================== 11 TESTS ============================
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY)
class MessageRepositoryTest {

    @Autowired private MessageRepository repository;
    @Autowired private TestEntityManager em;

    private ChatRoom chatRoom;
    private User sender;
    private User recipient;

    @BeforeEach
    void setup() {
        repository.deleteAll();

        sender = em.persist(User.builder()
                .email("s@tutr.com").passwordHash("h")
                .role(Role.STUDENT).accountStatus(AccountStatus.ACTIVE).build());

        recipient = em.persist(User.builder()
                .email("r@tutr.com").passwordHash("h")
                .role(Role.TUTOR).accountStatus(AccountStatus.ACTIVE).build());

        chatRoom = em.persist(ChatRoom.builder()
                .roomId("room1")
                .studentUserId(sender.getId())
                .tutorUserId(recipient.getId())
                .isActive(true)
                .createdAt(LocalDateTime.now())
                .lastMessageAt(LocalDateTime.now())
                .build());

        Message hello = em.persist(Message.builder()
                .chatRoom(chatRoom).sender(sender).recipient(recipient)
                .content("Hello").messageType(MessageType.TEXT)
                .isRead(false)
                .isDeletedForSender(false).isDeletedForRecipient(false)
                .build());

        Message second = em.persist(Message.builder()
                .chatRoom(chatRoom).sender(sender).recipient(recipient)
                .content("Second message").messageType(MessageType.TEXT)
                .isRead(false)
                .isDeletedForSender(false).isDeletedForRecipient(false)
                .build());

        em.flush();

        hello.setSentAt(LocalDateTime.now().minusSeconds(1));
        second.setSentAt(LocalDateTime.now());

        em.flush();
        em.clear();
    }

    // 1. findByChatRoomOrderBySentAtDesc
    @Test
    void findByChatRoom_orderedDesc() {
        List<Message> result = repository.findByChatRoomOrderBySentAtDesc(
                chatRoom, PageRequest.of(0, 10));
        assertThat(result).hasSize(2);
    }

    // 2. findFirstByChatRoomOrderBySentAtDescForUserNative — latest for user
    @Test
    void findFirstByChatRoomForUser_returnsLatest() {
        Message latest = repository.findFirstByChatRoomOrderBySentAtDescForUserNative(
                chatRoom.getId(), recipient.getId());
        assertThat(latest).isNotNull();
        assertThat(latest.getContent()).isEqualTo("Second message");
    }

    // 3. countUnreadMessagesForRoom
    @Test
    void countUnreadMessagesForRoom() {
        long unread = repository.countUnreadMessagesForRoom(chatRoom.getId(), recipient.getId());
        assertThat(unread).isEqualTo(2);
    }

    // 4. countTotalUnreadMessages
    @Test
    void countTotalUnreadMessages() {
        long unread = repository.countTotalUnreadMessages(recipient.getId());
        assertThat(unread).isEqualTo(2);
    }

    // 5. markAllAsRead — flags actually flipped (unread count AND per-row isRead)
    @Test
    void markAllAsRead_updatesFlags() {
        repository.markAllAsRead(chatRoom.getId(), recipient.getId());
        em.flush();
        em.clear();

        long unread = repository.countUnreadMessagesForRoom(chatRoom.getId(), recipient.getId());
        assertThat(unread).isZero();

        // 👇 NEW: assert the actual row flags, not just the aggregate
        List<Message> reloaded = repository.findMessagesForUser(
                chatRoom, recipient.getId(), PageRequest.of(0, 10));
        assertThat(reloaded).isNotEmpty();
        assertThat(reloaded).allMatch(Message::isRead, "all messages marked read");
    }

    // 6. deleteForSender
    @Test
    void deleteForSender_updatesFlag() {
        Message m = repository.findAll().get(0);
        repository.deleteForSender(m.getId());
        em.flush();
        em.clear();

        Message updated = repository.findById(m.getId()).orElseThrow();
        assertThat(updated.isDeletedForSender()).isTrue();
    }

    // 7. Recipient still sees sender-deleted messages (user-aware query)
    @Test
    void findFirstForUser_recipientStillSeesSenderDeletedMessage() {
        Message hello = repository.findAll().stream()
                .filter(m -> m.getContent().equals("Hello"))
                .findFirst()
                .orElseThrow();

        repository.deleteForSender(hello.getId());
        em.flush();
        em.clear();

        Message forSender = repository.findFirstByChatRoomOrderBySentAtDescForUserNative(
                chatRoom.getId(), sender.getId());
        assertThat(forSender).isNotNull();
        assertThat(forSender.getContent()).isEqualTo("Second message");

        List<Message> forRecipient = repository.findMessagesForUser(
                chatRoom, recipient.getId(), PageRequest.of(0, 10));
        assertThat(forRecipient).hasSize(2);
    }

    // 8. Location message persists lat/lng and reloads correctly
    @Test
    void locationMessage_persistsAndReloads() {
        Message loc = em.persist(Message.builder()
                .chatRoom(chatRoom).sender(sender).recipient(recipient)
                .content(" My location")
                .messageType(MessageType.TEXT)
                .latitude(31.5204).longitude(74.3587)
                .isRead(false)
                .isDeletedForSender(false).isDeletedForRecipient(false)
                .build());
        em.flush();
        em.clear();

        Message loaded = repository.findById(loc.getId()).orElseThrow();
        assertThat(loaded.getLatitude()).isEqualTo(31.5204);
        assertThat(loaded.getLongitude()).isEqualTo(74.3587);
        assertThat(loaded.getContent()).isEqualTo(" My location");
    }

    // ============================================================
    // NEW — read/delivered flag tests
    // These are the regression tests for the blue-tick bug:
    // after the recipient reads, findMessagesForUser (the reload
    // path the sender's client uses) MUST return isRead = true.
    // ============================================================

    // 9. markAllAsRead → sender's reload sees isRead = true
    @Test
    void markAllAsRead_recipientReads_senderReloadSeesIsReadTrue() {
        // Precondition: sender's reload sees isRead = false
        List<Message> before = repository.findMessagesForUser(
                chatRoom, sender.getId(), PageRequest.of(0, 10));
        assertThat(before).hasSize(2);
        assertThat(before).allMatch(m -> !m.isRead());

        // Recipient opens the chat → marks all read
        repository.markAllAsRead(chatRoom.getId(), recipient.getId());
        em.flush();
        em.clear();

        // Sender's reload must now see isRead = true on both rows
        List<Message> after = repository.findMessagesForUser(
                chatRoom, sender.getId(), PageRequest.of(0, 10));
        assertThat(after).hasSize(2);
        assertThat(after).allMatch(Message::isRead);
    }

    // 10. markAllAsRead by the sender must NOT flip the sender's own outgoing messages
    // (i.e. it only touches rows where recipient_id = caller)
    @Test
    void markAllAsRead_isScopedToRecipient_onlyIncomingAreFlipped() {
        // Sender marks read → only affects messages sent TO the sender, not their own outgoing
        repository.markAllAsRead(chatRoom.getId(), sender.getId());
        em.flush();
        em.clear();

        // Sender's outgoing messages must still be unread (recipient hasn't opened yet)
        List<Message> senderOutgoing = repository.findMessagesForUser(
                chatRoom, sender.getId(), PageRequest.of(0, 10));
        assertThat(senderOutgoing).allMatch(m -> !m.isRead(),
                "sender's own outgoing messages stay unread until recipient reads");

        // Recipient's unread count is still 2
        assertThat(repository.countUnreadMessagesForRoom(
                chatRoom.getId(), recipient.getId())).isEqualTo(2);
    }

    // 11. markDelivered flips the flag independently of isRead
    @Test
    void markDelivered_flipsDeliveredButNotRead() {
        Message m = repository.findFirstByChatRoomOrderBySentAtDescForUserNative(
                chatRoom.getId(), recipient.getId());
        assertThat(m.isDelivered()).isFalse();
        assertThat(m.isRead()).isFalse();

        repository.markDelivered(m.getId());
        em.flush();
        em.clear();

        Message reloaded = repository.findById(m.getId()).orElseThrow();
        assertThat(reloaded.isDelivered()).isTrue();
        assertThat(reloaded.isRead()).isFalse();

        // Sender reload: delivered = true, isRead = false → double grey (not blue)
        List<Message> senderView = repository.findMessagesForUser(
                chatRoom, sender.getId(), PageRequest.of(0, 10));
        Message target = senderView.stream()
                .filter(x -> x.getId().equals(m.getId()))
                .findFirst().orElseThrow();
        assertThat(target.isDelivered()).isTrue();
        assertThat(target.isRead()).isFalse();
    }
}