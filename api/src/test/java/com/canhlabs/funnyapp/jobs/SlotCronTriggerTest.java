package com.canhlabs.funnyapp.jobs;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.Trigger;
import org.springframework.scheduling.TriggerContext;
import org.springframework.scheduling.concurrent.SimpleAsyncTaskScheduler;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.scheduling.support.SimpleTriggerContext;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class SlotCronTriggerTest {

    private static final ZoneId UTC = ZoneOffset.UTC;
    private static final CronExpression EVERY_FIVE_MINUTES = CronExpression.parse("0 */5 * * * *");

    @Test
    void nextExecutionFollowsTheCronInItsZone() {
        SlotCronTrigger trigger = new SlotCronTrigger("0 0 3 * * *", ZoneId.of("Asia/Ho_Chi_Minh"));

        assertThat(trigger.nextExecution(completedAt("2026-12-28T10:00:00Z")))
                .isEqualTo(Instant.parse("2026-12-28T20:00:00Z"));
    }

    @Test
    void nextExecutionIsNullWhenTheCronNeverFires() {
        SlotCronTrigger trigger = new SlotCronTrigger("0 0 3 30 2 *", UTC);

        assertThat(trigger.nextExecution(completedAt("2026-12-28T10:00:00Z"))).isNull();
    }

    @Test
    void slotIsTheBoundaryWhenStartIsExactlyOnIt() {
        assertThat(slot("2026-12-28T10:05:00Z")).isEqualTo(Instant.parse("2026-12-28T10:05:00Z"));
    }

    @Test
    void slotIsTheBoundaryWhenStartIsLate() {
        assertThat(slot("2026-12-28T10:05:02.345Z")).isEqualTo(Instant.parse("2026-12-28T10:05:00Z"));
        assertThat(slot("2026-12-28T10:05:29.999Z")).isEqualTo(Instant.parse("2026-12-28T10:05:00Z"));
    }

    @Test
    void slotIsTheBoundaryWhenTheTimerFiresSlightlyEarly() {
        assertThat(slot("2026-12-28T10:04:59.998Z")).isEqualTo(Instant.parse("2026-12-28T10:05:00Z"));
    }

    @Test
    void slotIsTheStartSecondWhenNoBoundaryIsNear() {
        assertThat(slot("2026-12-28T10:07:12.900Z")).isEqualTo(Instant.parse("2026-12-28T10:07:12Z"));
    }

    @Test
    void slotIsTheStartSecondWhenTheCronNeverFires() {
        assertThat(SlotCronTrigger.currentSlot(CronExpression.parse("0 0 3 30 2 *"), UTC,
                Instant.parse("2026-12-28T10:07:12.900Z"))).isEqualTo(Instant.parse("2026-12-28T10:07:12Z"));
    }

    @Test
    void slotIsResolvedInTheJobZone() {
        assertThat(SlotCronTrigger.currentSlot(CronExpression.parse("0 0 3 * * *"), ZoneId.of("Asia/Ho_Chi_Minh"),
                Instant.parse("2026-12-28T20:00:01Z"))).isEqualTo(Instant.parse("2026-12-28T20:00:00Z"));
    }

    @Test
    void realSchedulerFireResolvesToThePlannedInstant() throws InterruptedException {
        // One fire per minute, two to three seconds from now.
        Instant planned = Instant.now().truncatedTo(ChronoUnit.SECONDS).plusSeconds(3);
        String cron = planned.atZone(UTC).getSecond() + " * * * * *";
        CountDownLatch fired = new CountDownLatch(1);
        AtomicReference<Instant> slot = new AtomicReference<>();

        SimpleAsyncTaskScheduler scheduler = startScheduler();
        try {
            scheduler.schedule(() -> {
                slot.set(SlotCronTrigger.currentSlot(CronExpression.parse(cron), UTC, Instant.now()));
                fired.countDown();
            }, new SlotCronTrigger(cron, UTC));
            assertThat(fired.await(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            scheduler.stop();
        }

        assertThat(slot.get()).isEqualTo(planned);
    }

    /** Pins why the trigger does not expose its last result: the running job would read a later fire. */
    @Test
    void realSchedulerComputesTheNextFireWhileTheJobRuns() throws InterruptedException {
        SlotCronTrigger trigger = new SlotCronTrigger("*/1 * * * * *", UTC);
        AtomicReference<Instant> lastComputed = new AtomicReference<>();
        Trigger recording = context -> {
            Instant next = trigger.nextExecution(context);
            lastComputed.set(next);
            return next;
        };
        CountDownLatch fired = new CountDownLatch(3);
        List<Boolean> sawLaterFire = new CopyOnWriteArrayList<>();

        SimpleAsyncTaskScheduler scheduler = startScheduler();
        try {
            scheduler.schedule(() -> {
                Instant start = Instant.now().truncatedTo(ChronoUnit.SECONDS);
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                sawLaterFire.add(lastComputed.get().isAfter(start));
                fired.countDown();
            }, recording);
            assertThat(fired.await(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            scheduler.stop();
        }

        assertThat(sawLaterFire).hasSizeGreaterThanOrEqualTo(3).startsWith(true, true, true);
    }

    private static SimpleAsyncTaskScheduler startScheduler() {
        SimpleAsyncTaskScheduler scheduler = new SimpleAsyncTaskScheduler();
        scheduler.setVirtualThreads(true);
        scheduler.start();
        return scheduler;
    }

    private static Instant slot(String start) {
        return SlotCronTrigger.currentSlot(EVERY_FIVE_MINUTES, UTC, Instant.parse(start));
    }

    private static TriggerContext completedAt(String instant) {
        Instant at = Instant.parse(instant);
        return new SimpleTriggerContext(at, at, at);
    }
}
