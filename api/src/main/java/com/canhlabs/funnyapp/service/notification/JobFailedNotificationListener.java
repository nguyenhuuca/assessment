package com.canhlabs.funnyapp.service.notification;

import com.canhlabs.funnyapp.entity.User;
import com.canhlabs.funnyapp.enums.NotificationType;
import com.canhlabs.funnyapp.event.JobFailedEvent;
import com.canhlabs.funnyapp.repo.NotificationRepository;
import com.canhlabs.funnyapp.repo.UserRepo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.Map;

/**
 * Tells every active admin (Admin tab of the notification dropdown) that a scheduled job failed. Repeated failures
 * of the same job collapse into one unread row per admin (group {@code job:<name>}, count goes up), so a job that
 * fails every minute does not flood the inbox. Runs on the async executor and never lets an exception escape.
 */
@Slf4j
@Component
public class JobFailedNotificationListener {

    static final String GROUP_PREFIX = "job:";

    private final UserRepo userRepo;
    private final NotificationRepository notificationRepository;
    private final NotificationPublisher publisher;
    private final JsonMapper objectMapper;

    public JobFailedNotificationListener(UserRepo userRepo,
                                         NotificationRepository notificationRepository,
                                         NotificationPublisher publisher,
                                         JsonMapper objectMapper) {
        this.userRepo = userRepo;
        this.notificationRepository = notificationRepository;
        this.publisher = publisher;
        this.objectMapper = objectMapper;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onJobFailed(JobFailedEvent event) {
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("snippet", event.jobName());
            if (event.error() != null) {
                payload.put("reason", event.error());
            }
            String json = objectMapper.writeValueAsString(payload);
            for (User admin : userRepo.findActiveAdmins()) {
                try {
                    notificationRepository.upsertGrouped(admin.getId(), NotificationType.JOB_FAILED.name(),
                            GROUP_PREFIX + event.jobName(), null, null, null, json);
                } catch (Exception e) {
                    log.error("Failed to store job-failed notification for admin {}", admin.getId(), e);
                    continue;
                }
                publisher.unreadChanged(admin.getId());
            }
        } catch (Exception e) {
            log.error("Failed to create job-failed notifications for job '{}'", event.jobName(), e);
        }
    }
}
