package com.canhlabs.funnyapp.jobs;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.canhlabs.funnyapp.entity.ScheduledJob;
import com.canhlabs.funnyapp.enums.JobRunResult;
import com.canhlabs.funnyapp.enums.JobTrigger;
import com.canhlabs.funnyapp.jobs.lock.ClusterJobLock;
import com.canhlabs.funnyapp.repo.ScheduledJobRepository;
import com.canhlabs.funnyapp.service.job.JobRunService;
import com.canhlabs.funnyapp.service.notification.NotificationDigestService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.Trigger;
import org.springframework.transaction.CannotCreateTransactionException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DynamicJobSchedulerTest {
    @Mock TaskScheduler taskScheduler;
    @Mock ScheduledJobRepository repository;
    @Mock JobRegistry registry;
    @Mock ScheduledFuture<?> future;
    @Mock JobRunService runService;
    @Mock ClusterJobLock lock;
    @Mock ScheduledFuture<?> renewalFuture;

    DynamicJobScheduler scheduler;
    ListAppender<ILoggingEvent> logs;
    Logger logger;

    @BeforeEach
    void setUp() {
        scheduler = new DynamicJobScheduler(taskScheduler, repository, registry, runService, lock);
        doReturn(future).when(taskScheduler).schedule(any(Runnable.class), any(Trigger.class));
        doReturn(renewalFuture).when(taskScheduler)
                .scheduleAtFixedRate(any(Runnable.class), any(Instant.class), any(Duration.class));
        when(lock.tryAcquire(anyString(), any())).thenReturn(true);
        when(lock.renew(anyString())).thenReturn(true);
        when(lock.holderId()).thenReturn("pod-a");
        when(lock.renewInterval()).thenReturn(Duration.ofSeconds(100));
        when(lock.lockedNames()).thenReturn(Set.of());
        logger = (Logger) LoggerFactory.getLogger(DynamicJobScheduler.class);
        logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(logs);
    }

    private static ScheduledJob job(String name, boolean enabled) {
        ScheduledJob j = new ScheduledJob();
        j.setName(name);
        j.setCron("0 */15 * * * *");
        j.setZone("Asia/Ho_Chi_Minh");
        j.setEnabled(enabled);
        return j;
    }

    private boolean logged(Level level, String fragment) {
        return logs.list.stream().anyMatch(e -> e.getLevel() == level && e.getFormattedMessage().contains(fragment));
    }

    /** The Runnable handed to the cron-trigger overload of TaskScheduler.schedule. */
    private Runnable scheduledTask() {
        ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);
        verify(taskScheduler).schedule(captor.capture(), any(Trigger.class));
        return captor.getValue();
    }

    // ── (a) startup ───────────────────────────────────────────────────────────

    @Test
    void scheduleAll_schedulesOnlyEnabledRowsWithCode() {
        when(registry.get("a")).thenReturn(() -> { });
        when(registry.get("b")).thenReturn(() -> { });
        when(registry.names()).thenReturn(Set.of("a", "b"));
        when(repository.findAll()).thenReturn(List.of(job("a", true), job("b", false)));

        scheduler.scheduleAll();

        verify(taskScheduler, times(1)).schedule(any(Runnable.class), any(Trigger.class));
    }

    @Test
    void scheduleAll_warnsForRowWithoutCodeAndCodeWithoutRow() {
        when(registry.get("a")).thenReturn(() -> { });
        when(registry.get("ghost")).thenReturn(null);
        when(registry.names()).thenReturn(Set.of("a", "orphan"));
        when(repository.findAll()).thenReturn(List.of(job("a", true), job("ghost", true)));

        scheduler.scheduleAll();

        assertThat(logged(Level.WARN, "'ghost' has no code")).isTrue();
        assertThat(logged(Level.WARN, "'orphan' has code but no scheduled_job row")).isTrue();
        verify(taskScheduler, times(1)).schedule(any(Runnable.class), any(Trigger.class));
    }

    // ── (e) startup failures ──────────────────────────────────────────────────

    @Test
    void scheduleAll_loadFails_logsErrorAndDoesNotThrow() {
        when(repository.findAll()).thenThrow(new IllegalStateException("db down"));

        scheduler.scheduleAll();

        assertThat(logged(Level.ERROR, "Cannot load")).isTrue();
        verify(taskScheduler, never()).schedule(any(Runnable.class), any(Trigger.class));
    }

    @Test
    void scheduleAll_noRows_logsError() {
        when(repository.findAll()).thenReturn(List.of());

        scheduler.scheduleAll();

        assertThat(logged(Level.ERROR, "no rows")).isTrue();
        verify(taskScheduler, never()).schedule(any(Runnable.class), any(Trigger.class));
    }

    // ── (b) reschedule ────────────────────────────────────────────────────────

    @Test
    void reschedule_cancelsOldFutureBeforeSchedulingNew() {
        when(registry.get("a")).thenReturn(() -> { });
        ScheduledFuture<?> second = mock(ScheduledFuture.class);
        doReturn(future, second).when(taskScheduler).schedule(any(Runnable.class), any(Trigger.class));

        scheduler.reschedule(job("a", true));
        scheduler.reschedule(job("a", true));

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(future, taskScheduler);
        order.verify(taskScheduler).schedule(any(Runnable.class), any(Trigger.class));
        order.verify(future).cancel(false);
        order.verify(taskScheduler).schedule(any(Runnable.class), any(Trigger.class));
    }

    @Test
    void reschedule_disabledJobEndsWithNoFuture() {
        when(registry.get("a")).thenReturn(() -> { });

        scheduler.reschedule(job("a", true));
        scheduler.reschedule(job("a", false));

        verify(future).cancel(false);
        verify(taskScheduler, times(1)).schedule(any(Runnable.class), any(Trigger.class));
    }

    @Test
    void reschedule_zoneNullUsesDefaultZone() {
        when(registry.get("a")).thenReturn(() -> { });
        ScheduledJob j = job("a", true);
        j.setZone(null);

        scheduler.reschedule(j);

        verify(taskScheduler).schedule(any(Runnable.class), any(Trigger.class));
    }

    // ── (c) overlap guard ─────────────────────────────────────────────────────

    @Test
    void run_whileRunning_isSkipped() {
        AtomicInteger runs = new AtomicInteger();
        AtomicBoolean nowAccepted = new AtomicBoolean(true);
        Runnable[] self = new Runnable[1];
        when(registry.get("a")).thenReturn(() -> {
            runs.incrementAndGet();
            self[0].run(); // a second fire while this one is in progress
            nowAccepted.set(scheduler.runNow("a"));
            assertThat(scheduler.isRunning("a")).isTrue();
        });
        scheduler.reschedule(job("a", true));
        self[0] = scheduledTask();

        self[0].run();

        assertThat(runs).hasValue(1);
        assertThat(nowAccepted).isFalse();
        assertThat(logged(Level.WARN, "still running")).isTrue();
        assertThat(scheduler.isRunning("a")).isFalse();
        verify(runService).record(eq("a"), eq(JobTrigger.SCHEDULE), eq(JobRunResult.SKIPPED), any(), any(), isNull());
        verify(runService).record(eq("a"), eq(JobTrigger.SCHEDULE), eq(JobRunResult.SUCCESS), any(), any(), isNull());
    }

    @Test
    void run_guardReleasedAfterException() {
        AtomicInteger runs = new AtomicInteger();
        when(registry.get("a")).thenReturn(() -> {
            runs.incrementAndGet();
            throw new IllegalStateException("boom");
        });
        scheduler.reschedule(job("a", true));
        Runnable task = scheduledTask();

        task.run();
        task.run();

        assertThat(runs).hasValue(2);
        assertThat(scheduler.isRunning("a")).isFalse();
    }

    // ── (d) result recording ──────────────────────────────────────────────────

    @Test
    void run_exceptionIsCaughtAndRecordedAsFailed() {
        when(registry.get("a")).thenReturn(() -> {
            throw new IllegalStateException("boom");
        });
        scheduler.reschedule(job("a", true));

        scheduledTask().run();

        ArgumentCaptor<Instant> start = ArgumentCaptor.forClass(Instant.class);
        ArgumentCaptor<Instant> end = ArgumentCaptor.forClass(Instant.class);
        ArgumentCaptor<Throwable> error = ArgumentCaptor.forClass(Throwable.class);
        verify(runService).record(eq("a"), eq(JobTrigger.SCHEDULE), eq(JobRunResult.FAILED),
                start.capture(), end.capture(), error.capture());
        assertThat(end.getValue()).isAfterOrEqualTo(start.getValue());
        assertThat(error.getValue()).isInstanceOf(IllegalStateException.class).hasMessage("boom");
    }

    @Test
    void run_realAppSchedulerJobThatFails_isRecordedAsFailed() {
        NotificationDigestService digestService = mock(NotificationDigestService.class);
        when(digestService.sendDigests()).thenThrow(new IllegalStateException("smtp down"));
        AppScheduler appScheduler = new AppScheduler(null, null, null, null, null, null, null, null, digestService, null, null, null, null, null);
        when(registry.get("notification-digest")).thenReturn(appScheduler::notificationDigest);
        scheduler.reschedule(job("notification-digest", true));

        scheduledTask().run();

        verify(runService).record(eq("notification-digest"), eq(JobTrigger.SCHEDULE), eq(JobRunResult.FAILED),
                any(), any(), any(IllegalStateException.class));
    }

    @Test
    void run_successIsRecorded() {
        when(registry.get("a")).thenReturn(() -> { });
        scheduler.reschedule(job("a", true));

        scheduledTask().run();

        verify(runService).record(eq("a"), eq(JobTrigger.SCHEDULE), eq(JobRunResult.SUCCESS), any(), any(), isNull());
    }

    @Test
    void run_historyWriteFailure_isLoggedAndDoesNotEscape() {
        AtomicInteger runs = new AtomicInteger();
        when(registry.get("a")).thenReturn(runs::incrementAndGet);
        doThrow(new IllegalStateException("db down")).when(runService)
                .record(anyString(), any(), any(), any(), any(), any());
        scheduler.reschedule(job("a", true));
        Runnable task = scheduledTask();

        task.run();
        task.run();

        assertThat(runs).hasValue(2);
        assertThat(scheduler.isRunning("a")).isFalse();
        assertThat(logged(Level.WARN, "Cannot record run of job 'a'")).isTrue();
    }

    // ── run now ───────────────────────────────────────────────────────────────

    @Test
    void runNow_schedulesImmediateRunEvenWhenDisabled() {
        AtomicInteger runs = new AtomicInteger();
        when(registry.get("a")).thenReturn(runs::incrementAndGet);
        ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);

        assertThat(scheduler.runNow("a")).isTrue();

        verify(taskScheduler).schedule(captor.capture(), any(Instant.class));
        captor.getValue().run();
        assertThat(runs).hasValue(1);
        verify(runService).record(eq("a"), eq(JobTrigger.MANUAL), eq(JobRunResult.SUCCESS), any(), any(), isNull());
    }

    @Test
    void runNow_unknownJobIsRejected() {
        when(registry.get("nope")).thenReturn(null);

        assertThat(scheduler.runNow("nope")).isFalse();
        assertThat(scheduler.hasCode("nope")).isFalse();
        assertThat(scheduler.isRunning("nope")).isFalse();
        verify(taskScheduler, never()).schedule(any(Runnable.class), any(Instant.class));
    }

    // ── cluster lock (ADR-0050) ───────────────────────────────────────────────

    /** Schedules job "a" with the given body and returns the cron Runnable. */
    private Runnable cronRunOf(Runnable body) {
        when(registry.get("a")).thenReturn(body);
        scheduler.reschedule(job("a", true));
        return scheduledTask();
    }

    private Runnable renewalTask() {
        ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);
        verify(taskScheduler).scheduleAtFixedRate(captor.capture(), any(Instant.class), eq(Duration.ofSeconds(100)));
        return captor.getValue();
    }

    @Test
    void cronRun_passesWholeSecondFireAtAndLogsStart() {
        Instant before = Instant.now();
        cronRunOf(() -> { }).run();

        ArgumentCaptor<Instant> fireAt = ArgumentCaptor.forClass(Instant.class);
        verify(lock).tryAcquire(eq("a"), fireAt.capture());
        assertThat(fireAt.getValue().getNano()).isZero();
        assertThat(fireAt.getValue()).isBetween(before.minusSeconds(31), Instant.now().plusSeconds(1));
        assertThat(logged(Level.INFO, "Job 'a' started on pod-a trigger=SCHEDULE")).isTrue();
        verify(lock).release("a");
        verify(renewalFuture).cancel(false);
    }

    @Test
    void manualRun_passesNoFireAt() {
        when(registry.get("a")).thenReturn(() -> { });
        ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);
        scheduler.runNow("a");
        verify(taskScheduler).schedule(captor.capture(), any(Instant.class));

        captor.getValue().run();

        verify(lock).tryAcquire("a", null);
    }

    @Test
    void run_lockNotAcquired_doesNotRunOrRecord() {
        when(lock.tryAcquire(anyString(), any())).thenReturn(false);
        AtomicInteger runs = new AtomicInteger();

        cronRunOf(runs::incrementAndGet).run();

        assertThat(runs).hasValue(0);
        assertThat(logged(Level.WARN, "not run: locked by another instance or slot already run")).isTrue();
        assertThat(scheduler.isRunning("a")).isFalse();
        verify(runService, never()).record(anyString(), any(), any(), any(), any(), any());
        verify(lock, never()).release(anyString());
        verify(taskScheduler, never())
                .scheduleAtFixedRate(any(Runnable.class), any(Instant.class), any(Duration.class));
    }

    @Test
    void run_acquireThrows_failsClosedAndNextFireTriesAgain() {
        when(lock.tryAcquire(anyString(), any()))
                .thenThrow(new CannotCreateTransactionException("db down"))
                .thenReturn(true);
        AtomicInteger runs = new AtomicInteger();
        Runnable task = cronRunOf(runs::incrementAndGet);

        task.run();

        assertThat(runs).hasValue(0);
        assertThat(logged(Level.ERROR, "cannot take the lock")).isTrue();
        assertThat(scheduler.isRunning("a")).isFalse();
        verify(runService, never()).record(anyString(), any(), any(), any(), any(), any());

        task.run();

        assertThat(runs).hasValue(1);
    }

    @Test
    void run_releaseThrows_stillRecordsSuccess() {
        doThrow(new IllegalStateException("db down")).when(lock).release("a");

        cronRunOf(() -> { }).run();

        verify(runService).record(eq("a"), eq(JobTrigger.SCHEDULE), eq(JobRunResult.SUCCESS), any(), any(), isNull());
        assertThat(logged(Level.WARN, "Cannot release the lock of job 'a'")).isTrue();
        assertThat(scheduler.isRunning("a")).isFalse();
    }

    @Test
    void run_renewalScheduleRejected_releasesAndRecordsFailed() {
        doThrow(new IllegalStateException("shutting down")).when(taskScheduler)
                .scheduleAtFixedRate(any(Runnable.class), any(Instant.class), any(Duration.class));
        AtomicInteger runs = new AtomicInteger();

        cronRunOf(runs::incrementAndGet).run();

        assertThat(runs).hasValue(0);
        verify(lock).release("a");
        verify(runService).record(eq("a"), eq(JobTrigger.SCHEDULE), eq(JobRunResult.FAILED),
                any(), any(), any(IllegalStateException.class));
    }

    @Test
    void renewal_extendsTheLeaseWhileRunning() {
        cronRunOf(() -> {
            Runnable renew = renewalTask();
            renew.run();
            renew.run();
            verify(renewalFuture, never()).cancel(anyBoolean());
        }).run();

        verify(lock, times(2)).renew("a");
        verify(renewalFuture).cancel(false);
    }

    @Test
    void renewal_lostLock_logsErrorAndStopsButBodyFinishes() {
        when(lock.renew("a")).thenReturn(false);

        cronRunOf(() -> {
            Runnable renew = renewalTask();
            renew.run();
            renew.run();
            verify(renewalFuture).cancel(false);
        }).run();

        verify(lock, times(1)).renew("a");
        assertThat(logged(Level.ERROR, "Job 'a' lost its lock on pod-a; another instance may run it")).isTrue();
        verify(runService).record(eq("a"), eq(JobTrigger.SCHEDULE), eq(JobRunResult.SUCCESS), any(), any(), isNull());
    }

    @Test
    void renewal_error_logsWarnAndKeepsGoing() {
        when(lock.renew("a")).thenThrow(new IllegalStateException("db down")).thenReturn(true);

        cronRunOf(() -> {
            Runnable renew = renewalTask();
            renew.run();
            renew.run();
            verify(renewalFuture, never()).cancel(anyBoolean());
        }).run();

        verify(lock, times(2)).renew("a");
        assertThat(logged(Level.WARN, "Cannot renew the lock of job 'a'")).isTrue();
    }

    @Test
    void renewal_tickAfterTheRunEndedDoesNothing() {
        cronRunOf(() -> { }).run();

        renewalTask().run();

        verify(lock, never()).renew(anyString());
    }

    @Test
    void runNow_lockedByAnotherInstanceIsRejected() {
        when(registry.get("a")).thenReturn(() -> { });
        when(lock.lockedNames()).thenReturn(Set.of("a"));

        assertThat(scheduler.isRunning("a")).isTrue();
        assertThat(scheduler.runNow("a")).isFalse();
        verify(taskScheduler, never()).schedule(any(Runnable.class), any(Instant.class));
    }

    @Test
    void runningNames_joinsLocalAndClusterRuns() {
        when(lock.lockedNames()).thenReturn(Set.of("remote"));

        cronRunOf(() -> assertThat(scheduler.runningNames()).containsExactlyInAnyOrder("a", "remote")).run();

        assertThat(scheduler.runningNames()).containsExactly("remote");
        verify(runService).record(eq("a"), eq(JobTrigger.SCHEDULE), eq(JobRunResult.SUCCESS), any(), any(), isNull());
    }

    @Test
    void isRunning_lockReadFails_reportsLocalStateOnly() {
        when(lock.lockedNames()).thenThrow(new CannotCreateTransactionException("db down"));

        assertThat(scheduler.isRunning("a")).isFalse();
        assertThat(scheduler.runningNames()).isEmpty();
        assertThat(logged(Level.WARN, "Cannot read the job locks")).isTrue();
    }
}
