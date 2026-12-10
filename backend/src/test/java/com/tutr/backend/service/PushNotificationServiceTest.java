package com.tutr.backend.service;

import com.tutr.backend.model.entity.DeviceToken;
import com.tutr.backend.repository.DeviceTokenRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PushNotificationServiceTest {

    @Mock private DeviceTokenRepository tokenRepo;
    @Mock private NotificationService notificationService;

    @InjectMocks private PushNotificationService pushNotificationService;

    // ============================================================
    // 1. saveToken — NEW deviceId → inserts new row
    // ============================================================
    @Test
    void saveToken_newDeviceId_inserts() {
        when(tokenRepo.findByDeviceId("device-A")).thenReturn(Optional.empty());

        pushNotificationService.saveToken(1L, "new-token", "android", "device-A");

        verify(tokenRepo).findByDeviceId("device-A");
        verify(tokenRepo).save(any(DeviceToken.class));
        verify(tokenRepo, never()).deleteByUserId(anyLong());
    }

    // ============================================================
    // 2. saveToken — EXISTING deviceId → updates existing row
    // ============================================================
    @Test
    void saveToken_existingDeviceId_updates() {
        DeviceToken existing = DeviceToken.builder()
                .id(99L)
                .userId(1L)
                .token("old-token")
                .deviceId("device-A")
                .platform("android")
                .build();

        when(tokenRepo.findByDeviceId("device-A")).thenReturn(Optional.of(existing));

        pushNotificationService.saveToken(2L, "new-token", "ios", "device-A");

        // Existing row is mutated and saved
        assertThat(existing.getUserId()).isEqualTo(2L);
        assertThat(existing.getToken()).isEqualTo("new-token");
        assertThat(existing.getPlatform()).isEqualTo("ios");
        verify(tokenRepo).save(existing);
    }

    // ============================================================
    // 3. saveToken — blank token or null deviceId → no-op
    // ============================================================
    @Test
    void saveToken_blankToken_noOp() {
        pushNotificationService.saveToken(1L, "  ", "android", "device-A");
        pushNotificationService.saveToken(1L, "token", "android", null);

        verify(tokenRepo, never()).findByDeviceId(anyString());
        verify(tokenRepo, never()).save(any());
    }

    // ============================================================
    // 4. removeToken — deletes by deviceId
    // ============================================================
    @Test
    void removeToken_deletesByDeviceId() {
        pushNotificationService.removeToken("device-A");

        verify(tokenRepo).deleteByDeviceId("device-A");
        verify(tokenRepo, never()).deleteByToken(anyString());
    }

    // ============================================================
    // 5. removeToken — blank deviceId → no-op
    // ============================================================
    @Test
    void removeToken_blankDeviceId_noOp() {
        pushNotificationService.removeToken("");
        pushNotificationService.removeToken(null);

        verify(tokenRepo, never()).deleteByDeviceId(any());
    }

    // ============================================================
    // 6. sendToUser — no device tokens → saves history only
    // ============================================================
    @Test
    void sendToUser_noTokens_savesHistoryOnly() {
        when(notificationService.saveAndReturnId(anyLong(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any())).thenReturn(500L);
        when(tokenRepo.findByUserId(1L)).thenReturn(Collections.emptyList());

        Map<String, String> data = new HashMap<>();
        data.put("type", "test");

        pushNotificationService.sendToUser(1L, "Title", "Body", data);

        verify(notificationService).saveAndReturnId(eq(1L), eq("test"),
                eq("Title"), eq("Body"), any(), any(), any(), any(), any());
        verify(tokenRepo).findByUserId(1L);
    }

    // ============================================================
    // 7. sendToUser — notification save failure still tries push
    // ============================================================
    @Test
    void sendToUser_saveFailure_stillHandles() {
        when(notificationService.saveAndReturnId(anyLong(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any())).thenThrow(new RuntimeException("DB down"));
        when(tokenRepo.findByUserId(1L)).thenReturn(Collections.emptyList());

        pushNotificationService.sendToUser(1L, "Title", "Body", Map.of("type", "test"));

        verify(tokenRepo).findByUserId(1L);
    }
}