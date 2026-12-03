package com.canhlabs.funnyapp.service.notification;

import com.canhlabs.funnyapp.config.JsonMappers;
import com.canhlabs.funnyapp.entity.User;
import com.canhlabs.funnyapp.enums.JobTrigger;
import com.canhlabs.funnyapp.enums.NotificationType;
import com.canhlabs.funnyapp.event.JobFailedEvent;
import com.canhlabs.funnyapp.repo.NotificationRepository;
import com.canhlabs.funnyapp.repo.UserRepo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class JobFailedNotificationListenerTest {

    @Mock UserRepo userRepo;
    @Mock NotificationRepository notificationRepository;
    @Mock NotificationPublisher publisher;

    JobFailedNotificationListener listener;

    @BeforeEach
    void setUp() {
        listener = new JobFailedNotificationListener(userRepo, notificationRepository, publisher, JsonMappers.create());
        when(userRepo.findActiveAdmins()).thenReturn(List.of(admin(1L), admin(2L)));
    }

    private static User admin(long id) {
        User u = new User();
        u.setId(id);
        return u;
    }

    @Test
    void notifiesEveryActiveAdmin_groupedPerJob() {
        listener.onJobFailed(new JobFailedEvent("db-backup-daily", JobTrigger.SCHEDULE, "IOException: disk full"));

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(notificationRepository).upsertGrouped(eq(1L), eq("JOB_FAILED"), eq("job:db-backup-daily"),
                isNull(), isNull(), isNull(), payload.capture());
        verify(notificationRepository).upsertGrouped(eq(2L), eq("JOB_FAILED"), eq("job:db-backup-daily"),
                isNull(), isNull(), isNull(), anyString());
        assertThat(payload.getValue()).contains("\"snippet\":\"db-backup-daily\"")
                .contains("\"reason\":\"IOException: disk full\"");
        verify(publisher).unreadChanged(1L);
        verify(publisher).unreadChanged(2L);
    }

    @Test
    void nullError_omitsReason() {
        listener.onJobFailed(new JobFailedEvent("sync", JobTrigger.MANUAL, null));

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(notificationRepository).upsertGrouped(eq(1L), anyString(), anyString(), isNull(), isNull(), isNull(),
                payload.capture());
        assertThat(payload.getValue()).doesNotContain("reason");
    }

    @Test
    void storeFailureForOneAdmin_stillNotifiesTheOthers() {
        doThrow(new RuntimeException("db")).when(notificationRepository)
                .upsertGrouped(eq(1L), anyString(), anyString(), any(), any(), any(), anyString());

        listener.onJobFailed(new JobFailedEvent("sync", JobTrigger.SCHEDULE, "x"));

        verify(publisher, never()).unreadChanged(1L);
        verify(publisher).unreadChanged(2L);
    }

    @Test
    void neverThrows() {
        when(userRepo.findActiveAdmins()).thenThrow(new RuntimeException("db down"));

        assertThatCode(() -> listener.onJobFailed(new JobFailedEvent("sync", JobTrigger.SCHEDULE, "x")))
                .doesNotThrowAnyException();
    }

    @Test
    void jobFailedIsAnAdminType() {
        assertThat(NotificationType.ADMIN_TYPES).contains(NotificationType.JOB_FAILED);
    }
}
