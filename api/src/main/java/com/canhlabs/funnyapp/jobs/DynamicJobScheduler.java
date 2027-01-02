package com.canhlabs.funnyapp.jobs;

import com.canhlabs.funnyapp.entity.ScheduledJob;
import com.canhlabs.funnyapp.enums.JobRunResult;
import com.canhlabs.funnyapp.enums.JobTrigger;
import com.canhlabs.funnyapp.jobs.lock.ClusterJobLock;
import com.canhlabs.funnyapp.repo.ScheduledJobRepository;
import com.canhlabs.funnyapp.service.job.JobRunService;
import com.canhlabs.funnyapp.service.job.JobScheduler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Schedules the {@link JobRegistry} jobs from the {@code scheduled_job} table (ADR-0023).
 * A run first takes a cluster-wide lease through {@link ClusterJobLock}, so each cron fire and each "Run now" runs on
 * one instance only (ADR-0050). A schedule change still applies to the pod that served it and persists for the next
 * start.
 * Every run is recorded through {@link JobRunService} (plan-job-run-history), including one skipped because this pod is
 * still running the job. A run that does not get the lock is only logged.
 */
@Slf4j
@Component
public class DynamicJobScheduler implements JobScheduler {

    private final TaskScheduler taskScheduler;
    private final ScheduledJobRepository repository;
    private final JobRegistry registry;
    private final JobRunService runs;
    private final ClusterJobLock lock;

    private final Map<String, ScheduledFuture<?>> futures = new ConcurrentHashMap<>();
    private final Map<String, AtomicBoolean> running = new ConcurrentHashMap<>();

    public DynamicJobScheduler(TaskScheduler taskScheduler, ScheduledJobRepository repository, JobRegistry registry,
                               JobRunService runs, ClusterJobLock lock) {
        this.taskScheduler = taskScheduler;
        this.repository = repository;
        this.registry = registry;
        this.runs = runs;
        this.lock = lock;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void scheduleAll() {
        List<ScheduledJob> rows;
        try {
            rows = repository.findAll();
        } catch (Exception e) {
            log.error("Cannot load scheduled_job rows; no job is scheduled", e);
            return;
        }
        if (rows.isEmpty()) {
            log.error("scheduled_job has no rows; no job is scheduled");
            return;
        }
        for (ScheduledJob row : rows) {
            if (registry.get(row.getName()) == null) {
                log.warn("scheduled_job row '{}' has no code in JobRegistry; ignored", row.getName());
                continue;
            }
            reschedule(row);
        }
        for (String name : registry.names()) {
            if (rows.stream().noneMatch(r -> r.getName().equals(name))) {
                log.warn("Job '{}' has code but no scheduled_job row; not scheduled", name);
            }
        }
    }

    @Override
    public void reschedule(ScheduledJob job) {
        String name = job.getName();
        Runnable task = registry.get(name);
        futures.compute(name, (key, old) -> {
            if (old != null) {
                old.cancel(false);
            }
            if (!job.isEnabled() || task == null) {
                return null;
            }
            ZoneId zone = job.getZone() == null ? ZoneId.systemDefault() : ZoneId.of(job.getZone());
            String cron = job.getCron();
            log.info("Scheduling job '{}' cron='{}' zone={}", name, cron, zone);
            SlotCronTrigger trigger = new SlotCronTrigger(cron, zone);
            CronExpression expression = CronExpression.parse(cron);
            return taskScheduler.schedule(() -> execute(name, task, JobTrigger.SCHEDULE,
                    SlotCronTrigger.currentSlot(expression, zone, Instant.now())), trigger);
        });
    }

    @Override
    public boolean runNow(String name) {
        Runnable task = registry.get(name);
        if (task == null || isRunning(name)) {
            return false;
        }
        taskScheduler.schedule(() -> execute(name, task, JobTrigger.MANUAL, null), Instant.now());
        return true;
    }

    @Override
    public boolean isRunning(String name) {
        AtomicBoolean flag = running.get(name);
        return (flag != null && flag.get()) || lockedNames().contains(name);
    }

    @Override
    public Set<String> runningNames() {
        Set<String> names = new HashSet<>(lockedNames());
        running.forEach((name, flag) -> {
            if (flag.get()) {
                names.add(name);
            }
        });
        return names;
    }

    @Override
    public boolean hasCode(String name) {
        return registry.get(name) != null;
    }

    /** @param fireAt planned cron fire time, or null for a manual run */
    private void execute(String name, Runnable task, JobTrigger trigger, Instant fireAt) {
        Instant start = Instant.now();
        AtomicBoolean flag = guard(name);
        if (!flag.compareAndSet(false, true)) {
            log.warn("Job '{}' is still running; this run is skipped", name);
            record(name, trigger, JobRunResult.SKIPPED, start, null);
            return;
        }
        JobRunResult result = JobRunResult.SUCCESS;
        Exception error = null;
        try {
            if (!acquire(name, trigger, fireAt)) {
                return;
            }
            log.info("Job '{}' started on {} trigger={} fireAt={}", name, lock.holderId(), trigger, fireAt);
            LeaseRenewal renewal = new LeaseRenewal(name);
            try {
                renewal.start();
                task.run();
            } catch (Exception e) {
                result = JobRunResult.FAILED;
                error = e;
                log.error("Job '{}' failed", name, e);
            } finally {
                renewal.stop();
                release(name);
            }
        } finally {
            flag.set(false);
        }
        record(name, trigger, result, start, error);
    }

    /** Fails closed: a run that cannot confirm it holds the lock does not start. */
    private boolean acquire(String name, JobTrigger trigger, Instant fireAt) {
        try {
            if (lock.tryAcquire(name, fireAt)) {
                return true;
            }
            log.warn("Job '{}' trigger={} fireAt={} not run: locked by another instance or slot already run",
                    name, trigger, fireAt);
        } catch (RuntimeException e) {
            // not only DataAccessException: with the DB down the transaction itself cannot start
            log.error("Job '{}' trigger={} fireAt={} not run: cannot take the lock", name, trigger, fireAt, e);
        }
        return false;
    }

    private void release(String name) {
        try {
            lock.release(name);
        } catch (RuntimeException e) {
            log.warn("Cannot release the lock of job '{}'; it expires with its lease", name, e);
        }
    }

    private Set<String> lockedNames() {
        try {
            return lock.lockedNames();
        } catch (RuntimeException e) {
            log.warn("Cannot read the job locks; only this instance's runs are reported", e);
            return Set.of();
        }
    }

    /** History is best effort: a failed write is logged and never fails the job or the scheduler thread. */
    private void record(String name, JobTrigger trigger, JobRunResult result, Instant start, Exception error) {
        try {
            runs.record(name, trigger, result, start, Instant.now(), error);
        } catch (RuntimeException e) {
            log.warn("Cannot record run of job '{}' result={}: {}", name, result, e.toString());
        }
    }

    private AtomicBoolean guard(String name) {
        return running.computeIfAbsent(name, k -> new AtomicBoolean());
    }

    /** Keeps the lease of one run alive until the run ends or the lock is lost. */
    private final class LeaseRenewal implements Runnable {

        private final String name;
        private volatile ScheduledFuture<?> future;
        private volatile boolean stopped;

        private LeaseRenewal(String name) {
            this.name = name;
        }

        void start() {
            Duration interval = lock.renewInterval();
            future = taskScheduler.scheduleAtFixedRate(this, Instant.now().plus(interval), interval);
        }

        void stop() {
            stopped = true;
            if (future != null) {
                future.cancel(false);
            }
        }

        @Override
        public void run() {
            if (stopped) {
                return;
            }
            try {
                // a tick that overlaps the end of the run finds the lock released, which is not a loss
                if (!lock.renew(name) && !stopped) {
                    log.error("Job '{}' lost its lock on {}; another instance may run it", name, lock.holderId());
                    stop();
                }
            } catch (RuntimeException e) {
                log.warn("Cannot renew the lock of job '{}'; trying again at the next interval", name, e);
            }
        }
    }
}
