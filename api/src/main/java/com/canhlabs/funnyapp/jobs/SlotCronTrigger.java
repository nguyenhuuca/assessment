package com.canhlabs.funnyapp.jobs;

import org.springframework.scheduling.Trigger;
import org.springframework.scheduling.TriggerContext;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.scheduling.support.CronTrigger;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;

/**
 * A {@link CronTrigger} plus {@link #currentSlot}, which tells a running job the planned instant of its fire
 * (distributed job lock, spec FR-3, ADR-0050).
 *
 * <p>The trigger does not remember what {@code nextExecution} returned. With virtual threads Boot uses
 * {@code SimpleAsyncTaskScheduler}, which hands the job to a new thread and computes the next fire at once,
 * so a remembered value read inside the job is usually already the following fire, and sometimes the current
 * one. The slot is derived from the cron expression and the job's start time instead.
 */
public class SlotCronTrigger implements Trigger {

    /** Longest start delay that still resolves to the planned slot. */
    private static final Duration LOOK_BACK = Duration.ofSeconds(30);

    /** A timer can fire slightly before the wall clock reaches the boundary. */
    private static final Duration EARLY_TOLERANCE = Duration.ofSeconds(1);

    private final CronTrigger delegate;

    public SlotCronTrigger(String cron, ZoneId zone) {
        this.delegate = new CronTrigger(cron, zone);
    }

    @Override
    public Instant nextExecution(TriggerContext context) {
        return delegate.nextExecution(context);
    }

    /**
     * The planned instant, in whole seconds, of the fire that started at {@code start}. Every pod that starts
     * the same fire within the window gets the same value.
     *
     * <p>Valid only for crons with a period above 31 s; the admin API allows at most one run per minute.
     * A start more than 30 s late, or away from any cron boundary, yields {@code start} in whole seconds.
     */
    static Instant currentSlot(CronExpression cron, ZoneId zone, Instant start) {
        ZonedDateTime next = cron.next(start.minus(LOOK_BACK).atZone(zone));
        if (next != null && !next.toInstant().isAfter(start.plus(EARLY_TOLERANCE))) {
            return next.toInstant().truncatedTo(ChronoUnit.SECONDS);
        }
        return start.truncatedTo(ChronoUnit.SECONDS);
    }
}
