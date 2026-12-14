package com.tutr.backend.service;

import com.tutr.backend.admin.model.enums.AdminNotificationType;
import com.tutr.backend.admin.service.AdminNotificationService;
import com.tutr.backend.model.entity.StudentProfile;
import com.tutr.backend.model.entity.TutorProfile;
import com.tutr.backend.model.entity.TutorStudentConnection;
import com.tutr.backend.model.entity.User;
import com.tutr.backend.model.enums.AccountStatus;
import com.tutr.backend.model.enums.ConnectionStatus;
import com.tutr.backend.model.enums.Role;
import com.tutr.backend.repository.StudentProfileRepository;
import com.tutr.backend.repository.TutorProfileRepository;
import com.tutr.backend.repository.TutorStudentConnectionRepository;
import com.tutr.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// ===================================== 12 TESTS ============================
@ExtendWith(MockitoExtension.class)
class AccountServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private TutorProfileRepository tutorProfileRepository;
    @Mock private StudentProfileRepository studentProfileRepository;
    @Mock private TutorStudentConnectionRepository connectionRepository;
    @Mock private AdminNotificationService adminNotificationService;

    @InjectMocks private AccountService accountService;

    private User tutorUser;
    private User studentUser;
    private TutorProfile tutor;
    private StudentProfile student;

    @BeforeEach
    void setup() {
        tutorUser = User.builder()
                .id(10L).email("tutor@tutr.com")
                .role(Role.TUTOR).accountStatus(AccountStatus.ACTIVE)
                .build();
        tutor = TutorProfile.builder()
                .id(2L).user(tutorUser)
                .firstName("Ahmed").lastName("Khan")
                .build();

        studentUser = User.builder()
                .id(20L).email("student@tutr.com")
                .role(Role.STUDENT).accountStatus(AccountStatus.ACTIVE)
                .build();
        student = StudentProfile.builder().id(1L).user(studentUser).build();
    }

    // ============================================================
    // 1. deactivateTutor — success + sends admin notification
    // ============================================================
    @Test
    void deactivateTutor_success() {
        when(tutorProfileRepository.findById(2L)).thenReturn(Optional.of(tutor));
        when(connectionRepository.findByTutorIdAndStatusIn(eq(2L), anyList()))
                .thenReturn(List.of());

        accountService.deactivateTutorAccount(2L);

        assertThat(tutorUser.getAccountStatus()).isEqualTo(AccountStatus.INACTIVE);
        verify(userRepository).save(tutorUser);

        // ✅ Notification sent with the right type + deep-link path
        verify(adminNotificationService).notifyAllAdmins(
                eq(AdminNotificationType.TUTOR_DEACTIVATED),
                eq("Tutor Deactivated Account"),
                eq("Ahmed Khan deactivated their account"),
                eq(2L),
                eq("/tutors?open=2")
        );
    }

    // ============================================================
    // 2. deactivateTutor — already INACTIVE → throws, no notification
    // ============================================================
    @Test
    void deactivateTutor_alreadyInactive_throws() {
        tutorUser.setAccountStatus(AccountStatus.INACTIVE);
        when(tutorProfileRepository.findById(2L)).thenReturn(Optional.of(tutor));

        assertThatThrownBy(() -> accountService.deactivateTutorAccount(2L))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("already deactivated");

        verify(userRepository, never()).save(any());
        verify(adminNotificationService, never())
                .notifyAllAdmins(any(), any(), any(), any(), any());
    }

    // ============================================================
    // 3. deactivateTutor — active connections → throws, no notification
    // ============================================================
    @Test
    void deactivateTutor_hasActiveConnections_throws() {
        when(tutorProfileRepository.findById(2L)).thenReturn(Optional.of(tutor));
        when(connectionRepository.findByTutorIdAndStatusIn(eq(2L), anyList()))
                .thenReturn(List.of(TutorStudentConnection.builder().id(100L).build()));

        assertThatThrownBy(() -> accountService.deactivateTutorAccount(2L))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("active connections");

        assertThat(tutorUser.getAccountStatus()).isEqualTo(AccountStatus.ACTIVE);
        verify(userRepository, never()).save(any());
        verify(adminNotificationService, never())
                .notifyAllAdmins(any(), any(), any(), any(), any());
    }

    // ============================================================
    // 4. reactivateTutor — success + sends admin notification
    // ============================================================
    @Test
    void reactivateTutor_success() {
        tutorUser.setAccountStatus(AccountStatus.INACTIVE);
        when(tutorProfileRepository.findById(2L)).thenReturn(Optional.of(tutor));

        accountService.reactivateTutorAccount(2L);

        assertThat(tutorUser.getAccountStatus()).isEqualTo(AccountStatus.ACTIVE);
        verify(userRepository).save(tutorUser);

        // ✅ Notification sent with the right type + deep-link path
        verify(adminNotificationService).notifyAllAdmins(
                eq(AdminNotificationType.TUTOR_REACTIVATED),
                eq("Tutor Reactivated Account"),
                eq("Ahmed Khan reactivated their account"),
                eq(2L),
                eq("/tutors?open=2")
        );
    }

    // ============================================================
    // 5. reactivateTutor — not INACTIVE → throws, no notification
    // ============================================================
    @Test
    void reactivateTutor_notInactive_throws() {
        when(tutorProfileRepository.findById(2L)).thenReturn(Optional.of(tutor));

        assertThatThrownBy(() -> accountService.reactivateTutorAccount(2L))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("not deactivated");

        verify(adminNotificationService, never())
                .notifyAllAdmins(any(), any(), any(), any(), any());
    }

    // ============================================================
    // 6. deactivateStudent — success (no admin notification)
    // ============================================================
    @Test
    void deactivateStudent_success() {
        when(studentProfileRepository.findById(1L)).thenReturn(Optional.of(student));
        when(connectionRepository.findByStudentIdAndStatusIn(eq(1L), anyList()))
                .thenReturn(List.of());

        accountService.deactivateStudentAccount(1L);

        assertThat(studentUser.getAccountStatus()).isEqualTo(AccountStatus.INACTIVE);
        verify(userRepository).save(studentUser);

        // Students don't fire admin notifications
        verify(adminNotificationService, never())
                .notifyAllAdmins(any(), any(), any(), any(), any());
    }

    // ============================================================
    // 7. deactivateStudent — active connections → throws
    // ============================================================
    @Test
    void deactivateStudent_hasActiveConnections_throws() {
        when(studentProfileRepository.findById(1L)).thenReturn(Optional.of(student));
        when(connectionRepository.findByStudentIdAndStatusIn(eq(1L), anyList()))
                .thenReturn(List.of(TutorStudentConnection.builder().id(100L).build()));

        assertThatThrownBy(() -> accountService.deactivateStudentAccount(1L))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("active connections");
    }

    // ============================================================
    // 8. getAccountStatus + isAccountActive
    // ============================================================
    @Test
    void getAccountStatus_and_isActive() {
        when(userRepository.findById(10L)).thenReturn(Optional.of(tutorUser));

        assertThat(accountService.getAccountStatus(10L)).isEqualTo(AccountStatus.ACTIVE);
        assertThat(accountService.isAccountActive(10L)).isTrue();

        tutorUser.setAccountStatus(AccountStatus.INACTIVE);

        assertThat(accountService.isAccountActive(10L)).isFalse();
    }

    // ============================================================
    // 9. NEW — deactivateTutor: notification failure must NOT break the deactivation
    // ============================================================
    @Test
    void deactivateTutor_notificationFailure_stillSucceeds() {
        when(tutorProfileRepository.findById(2L)).thenReturn(Optional.of(tutor));
        when(connectionRepository.findByTutorIdAndStatusIn(eq(2L), anyList()))
                .thenReturn(List.of());

        // Simulate the admin notification throwing (e.g. DB enum missing TUTOR_DEACTIVATED)
        doThrow(new RuntimeException("Data truncated for column 'type'"))
                .when(adminNotificationService)
                .notifyAllAdmins(any(), any(), any(), any(), any());

        // Should NOT throw — the try/catch in the service swallows it
        accountService.deactivateTutorAccount(2L);

        // The deactivation still succeeded
        assertThat(tutorUser.getAccountStatus()).isEqualTo(AccountStatus.INACTIVE);
        verify(userRepository).save(tutorUser);
    }

    // ============================================================
    // 10. NEW — reactivateTutor: notification failure must NOT break the reactivation
    // ============================================================
    @Test
    void reactivateTutor_notificationFailure_stillSucceeds() {
        tutorUser.setAccountStatus(AccountStatus.INACTIVE);
        when(tutorProfileRepository.findById(2L)).thenReturn(Optional.of(tutor));

        doThrow(new RuntimeException("Notification service down"))
                .when(adminNotificationService)
                .notifyAllAdmins(any(), any(), any(), any(), any());

        accountService.reactivateTutorAccount(2L);

        assertThat(tutorUser.getAccountStatus()).isEqualTo(AccountStatus.ACTIVE);
        verify(userRepository).save(tutorUser);
    }

    // ============================================================
    // 11. NEW — deactivateTutor: deep-link path includes the tutor id
    // ============================================================
    @Test
    void deactivateTutor_notificationPath_containsTutorId() {
        when(tutorProfileRepository.findById(2L)).thenReturn(Optional.of(tutor));
        when(connectionRepository.findByTutorIdAndStatusIn(eq(2L), anyList()))
                .thenReturn(List.of());

        accountService.deactivateTutorAccount(2L);

        verify(adminNotificationService).notifyAllAdmins(
                eq(AdminNotificationType.TUTOR_DEACTIVATED),
                anyString(),
                anyString(),
                eq(2L),
                eq("/tutors?open=2")
        );
    }

    // ============================================================
    // 12. NEW — reactivateTutor: deep-link path includes the tutor id
    // ============================================================
    @Test
    void reactivateTutor_notificationPath_containsTutorId() {
        tutorUser.setAccountStatus(AccountStatus.INACTIVE);
        when(tutorProfileRepository.findById(2L)).thenReturn(Optional.of(tutor));

        accountService.reactivateTutorAccount(2L);

        verify(adminNotificationService).notifyAllAdmins(
                eq(AdminNotificationType.TUTOR_REACTIVATED),
                anyString(),
                anyString(),
                eq(2L),
                eq("/tutors?open=2")
        );
    }
}