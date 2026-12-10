package com.tutr.backend.controller.notification;

import com.tutr.backend.dto.auth.RegisterTokenRequest;
import com.tutr.backend.service.PushNotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import com.tutr.backend.service.NotificationService;


import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final PushNotificationService pushService;
    private final NotificationService notificationService;

    @PostMapping("/register-token")
    public ResponseEntity<?> registerToken(@RequestBody RegisterTokenRequest req) {
        try {
            pushService.saveToken(
                    req.getUserId(),
                    req.getToken(),
                    req.getPlatform(),
                    req.getDeviceId());
            log.info(" Token registered for user {} (deviceId={})",
                    req.getUserId(), req.getDeviceId());
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            log.error("Token registration failed: {}", e.getMessage());
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/remove-token")
    public ResponseEntity<?> removeToken(@RequestBody Map<String, String> body) {
        try {
            String deviceId = body.get("deviceId");
            if (deviceId == null || deviceId.isBlank()) {
                return ResponseEntity.badRequest()
                        .body(Map.of("error", "deviceId is required"));
            }
            pushService.removeToken(deviceId);
            log.info(" Device token removed: deviceId={}", deviceId);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // ============================================================
// IN-APP NOTIFICATION HISTORY
// ============================================================

    @GetMapping("/user/{userId}")
    public ResponseEntity<?> getUserNotifications(@PathVariable Long userId) {
        try {
            return ResponseEntity.ok(notificationService.getUserNotifications(userId));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/user/{userId}/unread-count")
    public ResponseEntity<?> getUnreadNotificationCount(@PathVariable Long userId) {
        try {
            long count = notificationService.getUnreadCount(userId);
            return ResponseEntity.ok(Map.of("unreadCount", count));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PatchMapping("/{id}/read")
    public ResponseEntity<?> markNotificationAsRead(
            @PathVariable Long id,
            @RequestParam Long userId) {
        try {
            notificationService.markAsRead(id, userId);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PatchMapping("/user/{userId}/read-all")
    public ResponseEntity<?> markAllNotificationsAsRead(@PathVariable Long userId) {
        try {
            notificationService.markAllAsRead(userId);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    @PatchMapping("/room/{roomId}/read-all")
    public ResponseEntity<?> markRoomNotificationsRead(
            @PathVariable Long roomId,
            @RequestParam Long userId) {
        try {
            notificationService.markAllForRoomAsRead(roomId, userId);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteNotification(
            @PathVariable Long id,
            @RequestParam Long userId) {
        try {
            notificationService.delete(id, userId);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
}