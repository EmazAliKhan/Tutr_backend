package com.tutr.backend.service;

import com.tutr.backend.dto.chat.MessageResponse;
import com.tutr.backend.dto.chat.SendMessageRequest;
import com.tutr.backend.model.entity.*;
import com.tutr.backend.model.enums.MessageType;
import com.tutr.backend.model.enums.Role;
import com.tutr.backend.repository.ChatRoomRepository;
import com.tutr.backend.repository.MessageRepository;
import com.tutr.backend.repository.UserRepository;
import com.tutr.backend.repository.TutorProfileRepository;
import com.tutr.backend.repository.StudentProfileRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class MessageService {

    private final MessageRepository messageRepository;
    private final ChatRoomRepository chatRoomRepository;
    private final UserRepository userRepository;
    private final TutorProfileRepository tutorProfileRepository;
    private final StudentProfileRepository studentProfileRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final WebSocketSessionTracker wsSessionTracker;

    @Transactional
    public MessageResponse sendMessage(SendMessageRequest request) {
        log.info("Sending message from user {} to user {} in room {}",
                request.getSenderId(), request.getRecipientId(), request.getChatRoomId());

        ChatRoom chatRoom = chatRoomRepository.findById(request.getChatRoomId())
                .orElseThrow(() -> new RuntimeException("Chat room not found"));

        if (!chatRoom.isActive()) {
            throw new RuntimeException("Chat room is inactive");
        }

        User sender = userRepository.findById(request.getSenderId())
                .orElseThrow(() -> new RuntimeException("Sender not found"));

        User recipient = userRepository.findById(request.getRecipientId())
                .orElseThrow(() -> new RuntimeException("Recipient not found"));

        MessageType messageType = MessageType.TEXT;
        if (request.getAudioUrl() != null && !request.getAudioUrl().isEmpty()) {
            messageType = MessageType.AUDIO;
        } else if (request.getFileUrl() != null && !request.getFileUrl().isEmpty()) {
            String fileType = request.getFileType();
            if (fileType != null && (
                    fileType.equalsIgnoreCase("jpg") ||
                            fileType.equalsIgnoreCase("jpeg") ||
                            fileType.equalsIgnoreCase("png") ||
                            fileType.equalsIgnoreCase("gif") ||
                            fileType.equalsIgnoreCase("webp"))) {
                messageType = MessageType.IMAGE;
            } else {
                messageType = MessageType.DOCUMENT;
            }
        }

        Message message = Message.builder()
                .chatRoom(chatRoom)
                .sender(sender)
                .recipient(recipient)
                .content(request.getContent())
                .messageType(messageType)
                .audioUrl(request.getAudioUrl())
                .audioDuration(request.getAudioDuration())
                .fileUrl(request.getFileUrl())
                .fileName(request.getFileName())
                .fileSize(request.getFileSize())
                .fileType(request.getFileType())
                .replyToMessageId(request.getReplyToMessageId())
                .latitude(request.getLatitude())
                .longitude(request.getLongitude())
                .sentAt(LocalDateTime.now())
                .isRead(false)
                .isDeletedForSender(false)
                .isDeletedForRecipient(false)
                .build();

        message = messageRepository.save(message);

        chatRoom.setLastMessageAt(LocalDateTime.now());
        chatRoomRepository.save(chatRoom);

        log.debug("Message sent successfully with ID: {}", message.getId());

        MessageResponse response = convertToResponse(message);
        sendRealTimeNotification(response, recipient.getId());

// 👇 Only mark delivered if recipient has an active WebSocket session
        if (wsSessionTracker.isUserOnline(recipient.getId())) {
            message.setDelivered(true);
            message.setDeliveredAt(LocalDateTime.now());
            messageRepository.save(message);

            messagingTemplate.convertAndSendToUser(
                    sender.getId().toString(),
                    "/queue/delivery-receipts",
                    java.util.Map.of("messageId", message.getId())
            );

            log.debug("✅ Message {} delivered (recipient {} online)",
                    message.getId(), recipient.getId());
        } else {
            log.debug("⏸️ Message {} NOT delivered (recipient {} offline)",
                    message.getId(), recipient.getId());
        }

        return response;
    }

    // Added userId parameter
    @Transactional(readOnly = true)
    public List<MessageResponse> getMessages(Long roomId, Long userId, int page, int size) {
        log.debug("Getting messages for room: {}, user: {}, page: {}, size: {}", roomId, userId, page, size);

        ChatRoom chatRoom = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new RuntimeException("Chat room not found"));

        // Use findMessagesForUser with userId
        List<Message> messages = messageRepository
                .findMessagesForUser(chatRoom, userId, PageRequest.of(page, size));

        return messages.stream()
                .map(this::convertToResponse)
                .collect(Collectors.toList());
    }

    @Transactional
    public void markAsRead(Long messageId) {
        log.debug("Marking message as read: {}", messageId);

        Message message = messageRepository.findById(messageId)
                .orElseThrow(() -> new RuntimeException("Message not found"));

        message.setRead(true);
        message.setReadAt(LocalDateTime.now());
        messageRepository.save(message);
    }

        @Transactional
        public void markAllAsRead(Long roomId, Long userId) {
            log.debug("Marking all messages as read in room: {} for user: {}", roomId, userId);
            messageRepository.markAllAsRead(roomId, userId);

            // 👇 Notify sender(s) that messages were read
            try {
                ChatRoom room = chatRoomRepository.findById(roomId).orElse(null);
                if (room == null) return;

                Long otherUserId = room.getStudentUserId().equals(userId)
                        ? room.getTutorUserId()
                        : room.getStudentUserId();

                messagingTemplate.convertAndSendToUser(
                        otherUserId.toString(),
                        "/queue/read-receipts",
                        java.util.Map.of("roomId", roomId, "readBy", userId)
                );
            } catch (Exception e) {
                log.warn("Read receipt failed: {}", e.getMessage());
            }
        }

    @Transactional
    public void markDelivered(Long messageId, Long senderId) {
        Message message = messageRepository.findById(messageId).orElse(null);
        if (message == null) return;

        if (!message.isDelivered()) {
            message.setDelivered(true);
            message.setDeliveredAt(LocalDateTime.now());
            messageRepository.save(message);
        }

        try {
            messagingTemplate.convertAndSendToUser(
                    senderId.toString(),
                    "/queue/delivery-receipts",
                    java.util.Map.of("messageId", messageId)
            );
            log.debug("✅ Delivery receipt sent to sender {} for message {}", senderId, messageId);
        } catch (Exception e) {
            log.warn("Failed to send delivery receipt: {}", e.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public long getUnreadCount(Long userId) {
        log.debug("Getting unread count for user: {}", userId);
        return messageRepository.countTotalUnreadMessages(userId);
    }

    @Transactional
    public void deleteMessageForUser(Long messageId, Long userId) {
        log.debug("Deleting message {} for user: {}", messageId, userId);

        Message message = messageRepository.findById(messageId)
                .orElseThrow(() -> new RuntimeException("Message not found"));

        if (message.getSender().getId().equals(userId)) {
            messageRepository.deleteForSender(messageId);
        } else if (message.getRecipient().getId().equals(userId)) {
            messageRepository.deleteForRecipient(messageId);
        } else {
            throw new RuntimeException("User not authorized to delete this message");
        }
    }

    private String getUserFullName(User user) {
        if (user.getRole() == Role.TUTOR) {
            return tutorProfileRepository.findByUser(user)
                    .map(tutor -> tutor.getFirstName() + " " + tutor.getLastName())
                    .orElse("Tutor");
        } else {
            return studentProfileRepository.findByUser(user)
                    .map(student -> student.getFirstName() + " " + student.getLastName())
                    .orElse("Student");
        }
    }

    private String getUserImage(User user) {
        if (user.getRole() == Role.TUTOR) {
            return tutorProfileRepository.findByUser(user)
                    .map(TutorProfile::getProfilePictureUrl)
                    .orElse(null);
        } else {
            return studentProfileRepository.findByUser(user)
                    .map(StudentProfile::getProfilePictureUrl)
                    .orElse(null);
        }
    }

    private MessageResponse convertToResponse(Message message) {
        User sender = message.getSender();
        User recipient = message.getRecipient();

        //  Fetch reply parent info if exists
        Long replyToId = message.getReplyToMessageId();
        String replyToContent = null;
        String replyToSenderName = null;
        String replyToMessageType = null;

        if (replyToId != null) {
            Message parentMessage = messageRepository.findById(replyToId).orElse(null);
            if (parentMessage != null) {
                replyToContent = parentMessage.getContent();
                replyToSenderName = getUserFullName(parentMessage.getSender());
                replyToMessageType = parentMessage.getMessageType().toString();

                // If parent was audio/file, show a preview text instead
                if ("AUDIO".equals(replyToMessageType)) {
                    replyToContent = " Audio message";
                } else if ("IMAGE".equals(replyToMessageType)) {
                    replyToContent = "Image";
                } else if ("DOCUMENT".equals(replyToMessageType)
                        || "FILE".equals(replyToMessageType)) {
                    replyToContent = " " + (parentMessage.getFileName() != null
                            ? parentMessage.getFileName()
                            : "File");
                }
            }
        }

        return MessageResponse.builder()
                .id(message.getId())
                .chatRoomId(message.getChatRoom().getId())
                .senderId(sender.getId())
                .senderName(getUserFullName(sender))
                .senderImage(getUserImage(sender))
                .recipientId(recipient.getId())
                .content(message.getContent())
                .messageType(message.getMessageType().toString())
                .sentAt(message.getSentAt())
                .isRead(message.isRead())
                .delivered(message.isDelivered())
                .audioUrl(message.getAudioUrl())
                .audioDuration(message.getAudioDuration())
                .fileUrl(message.getFileUrl())
                .fileName(message.getFileName())
                .fileSize(message.getFileSize())
                .fileType(message.getFileType())
                .latitude(message.getLatitude())
                .longitude(message.getLongitude())
                .replyToMessageId(replyToId)
                .replyToContent(replyToContent)
                .replyToSenderName(replyToSenderName)
                .replyToMessageType(replyToMessageType)
                .build();
    }

    private void sendRealTimeNotification(MessageResponse message, Long recipientId) {
        try {
            messagingTemplate.convertAndSendToUser(
                    recipientId.toString(),
                    "/queue/messages",
                    message
            );

            messagingTemplate.convertAndSendToUser(
                    message.getSenderId().toString(),
                    "/queue/messages",
                    message
            );

            log.debug("Real-time notification sent for message: {}", message.getId());
        } catch (Exception e) {
            log.error("Failed to send real-time notification: {}", e.getMessage());
        }
    }
}