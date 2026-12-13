package com.tutr.backend.service;

import com.tutr.backend.model.entity.Message;
import com.tutr.backend.repository.MessageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectedEvent;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class WebSocketConnectListener {

    private final MessageRepository messageRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final MessageService messageService;

    @EventListener
    public void onConnected(SessionConnectedEvent event) {
        try {
            StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
            String user = accessor.getUser() != null ? accessor.getUser().getName() : null;
            if (user == null) return;

            Long userId = Long.parseLong(user);
            log.info("📨 Catching up undelivered messages for user {}", userId);

            // Find all undelivered messages where this user is the recipient
            List<Message> pending = messageRepository.findUndeliveredForRecipient(userId);
            if (pending.isEmpty()) {
                log.info("✅ No pending messages for user {}", userId);
                return;
            }

            log.info("📬 Found {} undelivered messages for user {}", pending.size(), userId);

            // Push each + mark delivered + notify sender
            for (Message msg : pending) {
                try {
                    // Mark delivered
                    msg.setDelivered(true);
                    msg.setDeliveredAt(LocalDateTime.now());
                    messageRepository.save(msg);

                    // Notify sender
                    messagingTemplate.convertAndSendToUser(
                            msg.getSender().getId().toString(),
                            "/queue/delivery-receipts",
                            Map.of("messageId", msg.getId())
                    );
                } catch (Exception e) {
                    log.warn("Failed to deliver message {}: {}", msg.getId(), e.getMessage());
                }
            }

            log.info("✅ Delivered {} pending messages to user {}", pending.size(), userId);
        } catch (Exception e) {
            log.warn("Failed to catch up messages: {}", e.getMessage());
        }
    }
}