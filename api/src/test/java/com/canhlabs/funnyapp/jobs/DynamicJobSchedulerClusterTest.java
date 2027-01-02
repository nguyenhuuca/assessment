package com.canhlabs.funnyapp.jobs;

import com.canhlabs.funnyapp.entity.ScheduledJob;
import com.canhlabs.funnyapp.enums.JobRunResult;
import com.canhlabs.funnyapp.enums.JobTrigger;
import com.canhlabs.funnyapp.jobs.lock.InMemoryClusterJobLock;
import com.canhlabs.funnyapp.repo.ScheduledJobRepository;
import com.canhlabs.funnyapp.service.job.JobRunService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.Trigger;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Two schedulers ("pods") share one lock store and one {@code job_run} recorder (spec-distributed-job-lock EC-1..EC-15).
 *
 * <p>A scheduler derives the fire slot from the real clock, so each test cron is a daily one that matched a few seconds
 * ago: every pod then resolves the same slot. Lease time runs on the store's own clock, which tests move forward.
 */
class DynamicJobSchedulerClusterTest {

    private static final String JOB = "a";
    private static final Duration LEASE = Duration.ofMinutes(5);
    private static final Duration RENEW = Duration.ofSeconds(100);
    private static final long TIMEOUT_SECONDS = 5;

    private final Instant base = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private final Instant firstSlot = base.minusSeconds(8);
    private final Instant secondSlot = base.minusSeconds(4);

    private final TickingClock clock = new TickingClock(base);
    private final InMemoryClusterJobLock.Store store = new InMemoryClusterJobLock.Store(clock);
    private final JobRunService runs = mock(JobRunService.class);
    private final AtomicInteger executions = new AtomicInteger();
    private final AtomicReference<Runnable> body = new AtomicReference<>(() -> { });
    private final ExecutorService executor = Executors.newFixedThreadPool(2);

    private final Pod podA = new Pod("pod-a");
    private final Pod podB = new Pod("pod-b");

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
    }

    /** One application instance with its own scheduler; its timers fire only when the test runs them. */
    private final class Pod {
        private final TaskScheduler taskScheduler = mock(TaskScheduler.class);
        private final DynamicJobScheduler scheduler;

        private Pod(String holderId) {
            JobRegistry registry = mock(JobRegistry.class);
            Runnable job = () -> {
                executions.incrementAndGet();
                body.get().run();
            };
            when(registry.get(JOB)).thenReturn(job);
            scheduler = new DynamicJobScheduler(taskScheduler, mock(ScheduledJobRepository.class), registry, runs,
                    new InMemoryClusterJobLock(store, holderId, LEASE, RENEW));
        }

        /** The cron fire of the given slot. */
        private Runnable cronFire(Instant slot) {
            ZonedDateTime at = slot.atZone(ZoneOffset.UTC);
            ScheduledJob row = new ScheduledJob();
            row.setName(JOB);
            row.setCron("%d %d %d * * *".formatted(at.getSecond(), at.getMinute(), at.getHour()));
            row.setZone("UTC");
            row.setEnabled(true);
            scheduler.reschedule(row);
            ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);
            verify(taskScheduler, atLeastOnce()).schedule(captor.capture(), any(Trigger.class));
            return captor.getValue();
        }

        /** An accepted "Run now", not yet started. */
        private Runnable manualFire() {
            assertThat(scheduler.runNow(JOB)).isTrue();
            ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);
            verify(taskScheduler, atLeastOnce()).schedule(captor.capture(), any(Instant.class));
            return captor.getValue();
        }

        private Runnable renewalTick() {
            ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);
            verify(taskScheduler).scheduleAtFixedRate(captor.capture(), any(Instant.class), eq(RENEW));
            return captor.getValue();
        }
    }

    /** Database clock: every read is 1 ms later than the one before, like {@code now()} across statements. */
    private static final class TickingClock extends Clock {
        private final AtomicReference<Instant> now;

        private TickingClock(Instant start) {
            this.now = new AtomicReference<>(start);
        }

        private void advance(Duration duration) {
            now.updateAndGet(t -> t.plus(duration));
        }

        @Override
        public Instant instant() {
            return now.updateAndGet(t -> t.plusMillis(1));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException();
        }
    }

    /** A body that stays inside the job until {@link #finish()}. */
    private final class HeldRun {
        private final CountDownLatch entered = new CountDownLatch(1);
        private final CountDownLatch gate = new CountDownLatch(1);
        private Future<?> run;

        private HeldRun start(Runnable fire) throws Exception {
            body.set(() -> {
                body.set(() -> { }); // only this run is held
                entered.countDown();
                await(gate);
            });
            run = executor.submit(fire);
            assertThat(entered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
            return this;
        }

        private void finish() throws Exception {
            gate.countDown();
            run.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            // a timeout is not an error: it happens only when both pods got in, and the counts then fail the test
            latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Starts both fires at the same moment; the winner stays in the job until the other one has returned. */
    private void race(Runnable first, Runnable second) throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(2);
        CountDownLatch loserReturned = new CountDownLatch(1);
        body.set(() -> await(loserReturned));
        Future<?> one = executor.submit(() -> fireAfter(barrier, first, loserReturned));
        Future<?> two = executor.submit(() -> fireAfter(barrier, second, loserReturned));
        one.get(TIMEOUT_SECONDS * 2, TimeUnit.SECONDS);
        two.get(TIMEOUT_SECONDS * 2, TimeUnit.SECONDS);
        body.set(() -> { });
    }

    private static void fireAfter(CyclicBarrier barrier, Runnable fire, CountDownLatch done) {
        try {
            barrier.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        fire.run();
        done.countDown();
    }

    /** Exactly this many {@code job_run} rows, all SUCCESS: a loser writes nothing. */
    private void assertRecorded(int scheduled, int manual) {
        verify(runs, times(scheduled))
                .record(eq(JOB), eq(JobTrigger.SCHEDULE), eq(JobRunResult.SUCCESS), any(), any(), isNull());
        verify(runs, times(manual))
                .record(eq(JOB), eq(JobTrigger.MANUAL), eq(JobRunResult.SUCCESS), any(), any(), isNull());
        verifyNoMoreInteractions(runs);
    }

    @RepeatedTest(20)
    void ec1_ec15_sameSlotAtTheSameMoment_runsOnce() throws Exception {
        race(podA.cronFire(firstSlot), podB.cronFire(firstSlot));

        assertThat(executions).hasValue(1);
        assertThat(store.lastFireAt(JOB)).isEqualTo(firstSlot);
        assertRecorded(1, 0);
    }

    @Test
    void ec2_fastJobAlreadyFinished_lateSecondPodDoesNotRunIt() {
        Runnable late = podB.cronFire(firstSlot);
        podA.cronFire(firstSlot).run();
        clock.advance(Duration.ofMillis(300));
        assertThat(podB.scheduler.isRunning(JOB)).isFalse();

        late.run();

        assertThat(executions).hasValue(1);
        assertRecorded(1, 0);
    }

    @Test
    void ec3_deadHolderBlocksUntilTheLeaseExpires_thenTheNextSlotRuns() throws Exception {
        // pod A never renews: its mocked timer is not run, as if the pod had died
        HeldRun dead = new HeldRun().start(podA.cronFire(firstSlot));

        clock.advance(LEASE.minusSeconds(60));
        assertThat(podB.scheduler.isRunning(JOB)).isTrue();
        assertThat(podB.scheduler.runNow(JOB)).isFalse();
        podB.cronFire(secondSlot).run();
        assertThat(executions).hasValue(1);

        clock.advance(Duration.ofSeconds(61));
        assertThat(podB.scheduler.isRunning(JOB)).isFalse();
        podB.cronFire(secondSlot).run();

        assertThat(executions).hasValue(2);
        assertThat(store.lockedBy(JOB)).isEqualTo("pod-b");
        assertRecorded(1, 0);
        dead.finish();
    }

    @Test
    void ec4_runLongerThanTheLease_isKeptByRenewal() throws Exception {
        HeldRun longRun = new HeldRun().start(podA.cronFire(firstSlot));
        Runnable renew = podA.renewalTick();
        Runnable other = podB.cronFire(secondSlot);

        for (int i = 0; i < 8; i++) { // 800 s against a 300 s lease
            clock.advance(RENEW);
            renew.run();
            other.run();
            assertThat(store.lockedBy(JOB)).isEqualTo("pod-a");
            assertThat(store.lockedUntil(JOB)).isAfter(clock.instant().plus(LEASE).minusSeconds(1));
        }
        assertThat(executions).hasValue(1);
        longRun.finish();

        assertThat(podB.scheduler.isRunning(JOB)).isFalse();
        assertRecorded(1, 0);
    }

    @Test
    void ec6_sameSlotAfterALostLease_isNotRunAgain() throws Exception {
        HeldRun paused = new HeldRun().start(podA.cronFire(firstSlot));
        clock.advance(LEASE.plusSeconds(1));
        assertThat(podB.scheduler.isRunning(JOB)).isFalse();

        podB.cronFire(firstSlot).run();

        assertThat(executions).hasValue(1);
        assertThat(store.lockedBy(JOB)).isEqualTo("pod-a");
        paused.finish();
        assertRecorded(1, 0);
    }

    @Test
    void ec8_runNowOnBothPodsAtOnce_runsOnce() throws Exception {
        Runnable first = podA.manualFire();
        Runnable second = podB.manualFire();

        race(first, second);

        assertThat(executions).hasValue(1);
        assertRecorded(0, 1);
    }

    @Test
    void ec9_cronFireDuringAManualRun_isSkippedAndTheNextSlotRuns() throws Exception {
        HeldRun manual = new HeldRun().start(podA.manualFire());

        podB.cronFire(firstSlot).run();

        assertThat(executions).hasValue(1);
        assertThat(store.lastFireAt(JOB)).isNull();
        manual.finish();

        podB.cronFire(secondSlot).run();

        assertThat(executions).hasValue(2);
        assertThat(store.lastFireAt(JOB)).isEqualTo(secondSlot);
        assertRecorded(1, 1);
    }

    @Test
    void ec10_runNowRightAfterACronRun_runsAndKeepsTheSlot() {
        podA.cronFire(firstSlot).run();

        podB.manualFire().run();

        assertThat(executions).hasValue(2);
        assertThat(store.lastFireAt(JOB)).isEqualTo(firstSlot);
        assertRecorded(1, 1);
    }
}
