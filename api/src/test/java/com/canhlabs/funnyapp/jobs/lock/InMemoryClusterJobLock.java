package com.canhlabs.funnyapp.jobs.lock;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Test double of {@link PostgresClusterJobLock}: each method applies the WHERE clause of the matching statement in
 * spec-distributed-job-lock ("Database Changes", {@code JobLockRepository}) atomically. One instance is one pod;
 * instances sharing a {@link Store} contend like pods sharing {@code job_lock}. The store's clock plays the DB clock.
 * A change to the SQL must change this class in the same commit.
 */
public class InMemoryClusterJobLock implements ClusterJobLock {

    /** The {@code job_lock} table plus the database clock. */
    public static class Store {
        private final Map<String, Row> rows = new ConcurrentHashMap<>();
        private final Clock clock;

        public Store(Clock clock) {
            this.clock = clock;
        }

        /** Holder of the row, live or expired; null when there is no row. */
        public String lockedBy(String name) {
            Row row = rows.get(name);
            return row == null ? null : row.lockedBy();
        }

        public Instant lockedUntil(String name) {
            Row row = rows.get(name);
            return row == null ? null : row.lockedUntil();
        }

        public Instant lastFireAt(String name) {
            Row row = rows.get(name);
            return row == null ? null : row.lastFireAt();
        }
    }

    private record Row(String lockedBy, Instant lockedUntil, Instant lastFireAt) {
    }

    private final Store store;
    private final String holderId;
    private final Duration lease;
    private final Duration renewInterval;

    public InMemoryClusterJobLock(Store store, String holderId, Duration lease, Duration renewInterval) {
        this.store = store;
        this.holderId = holderId;
        this.lease = lease;
        this.renewInterval = renewInterval;
    }

    @Override
    public boolean tryAcquire(String name, Instant fireAt) {
        Instant slot = fireAt == null ? null : fireAt.truncatedTo(ChronoUnit.SECONDS);
        AtomicBoolean taken = new AtomicBoolean();
        store.rows.compute(name, (key, row) -> {
            Instant now = store.clock.instant();
            if (row != null) {
                boolean free = row.lockedUntil().isBefore(now);
                boolean newSlot = slot == null || row.lastFireAt() == null || row.lastFireAt().isBefore(slot);
                if (!free || !newSlot) {
                    return row;
                }
            }
            taken.set(true);
            Instant lastFireAt = slot != null || row == null ? slot : row.lastFireAt();
            return new Row(holderId, now.plus(lease), lastFireAt);
        });
        return taken.get();
    }

    @Override
    public boolean renew(String name) {
        AtomicBoolean renewed = new AtomicBoolean();
        store.rows.computeIfPresent(name, (key, row) -> {
            Instant now = store.clock.instant();
            if (!row.lockedBy().equals(holderId) || row.lockedUntil().isBefore(now)) {
                return row;
            }
            renewed.set(true);
            return new Row(holderId, now.plus(lease), row.lastFireAt());
        });
        return renewed.get();
    }

    @Override
    public void release(String name) {
        store.rows.computeIfPresent(name, (key, row) -> row.lockedBy().equals(holderId)
                ? new Row(holderId, store.clock.instant(), row.lastFireAt())
                : row);
    }

    @Override
    public void releaseAll() {
        store.rows.keySet().forEach(name -> store.rows.computeIfPresent(name, (key, row) -> {
            Instant now = store.clock.instant();
            return row.lockedBy().equals(holderId) && row.lockedUntil().isAfter(now)
                    ? new Row(holderId, now, row.lastFireAt())
                    : row;
        }));
    }

    @Override
    public Set<String> lockedNames() {
        Instant now = store.clock.instant();
        Set<String> names = new HashSet<>();
        store.rows.forEach((name, row) -> {
            if (row.lockedUntil().isAfter(now)) {
                names.add(name);
            }
        });
        return names;
    }

    @Override
    public String holderId() {
        return holderId;
    }

    @Override
    public Duration renewInterval() {
        return renewInterval;
    }
}
