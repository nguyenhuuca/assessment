package com.canhlabs.funnyapp.jobs.lock;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;

/** Cluster-wide lease lock for scheduled jobs, so each run happens on one instance only (ADR-0050). */
public interface ClusterJobLock {

    /**
     * Takes the lock of a job for this instance.
     *
     * @param name   job name
     * @param fireAt planned cron fire time, or null for a manual run
     * @return false when another run holds the lock or the fire slot was already taken
     */
    boolean tryAcquire(String name, Instant fireAt);

    /** Extends the lease; false when this instance no longer holds it. */
    boolean renew(String name);

    /** Frees the lock if this instance holds it. Never throws on a store error. */
    void release(String name);

    /** Frees every lock of this instance. Never throws on a store error. */
    void releaseAll();

    /** Names of the jobs locked by any instance right now. */
    Set<String> lockedNames();

    /** Identifier of this instance, constant for the life of the JVM. */
    String holderId();

    /** How often a running job should call {@link #renew(String)}. */
    Duration renewInterval();
}
