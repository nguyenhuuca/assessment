package com.canhlabs.funnyapp.service.job;

import com.canhlabs.funnyapp.entity.ScheduledJob;

import java.util.Set;

/**
 * Live schedule of the {@code scheduled_job} rows (ADR-0023). Implemented in the jobs layer
 * ({@code DynamicJobScheduler}), so the service layer does not depend on it.
 */
public interface JobScheduler {

    /** Replaces the live schedule of one job: cancels the old future, then schedules a new one if enabled. */
    void reschedule(ScheduledJob job);

    /** Starts a run now; false when the job is already running on any instance or has no code. */
    boolean runNow(String name);

    /** True when the job runs on any instance. */
    boolean isRunning(String name);

    /** Names of the jobs running on any instance; one lock query, for callers that list many jobs. */
    Set<String> runningNames();

    boolean hasCode(String name);
}
