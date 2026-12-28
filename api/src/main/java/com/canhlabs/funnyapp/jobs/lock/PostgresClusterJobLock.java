package com.canhlabs.funnyapp.jobs.lock;

import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.repo.JobLockRepository;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Set;

/** {@link ClusterJobLock} backed by the {@code job_lock} table (ADR-0050). */
@Component
@Slf4j
public class PostgresClusterJobLock implements ClusterJobLock {

    private static final Duration MIN_LEASE = Duration.ofSeconds(30);
    private static final int MAX_HOLDER_LENGTH = 128;
    private static final int SUFFIX_BYTES = 4;

    private final JobLockRepository repository;
    private final Duration lease;
    private final Duration renewInterval;
    private final String holderId;

    public PostgresClusterJobLock(JobLockRepository repository, AppProperties properties) {
        AppProperties.Jobs.Lock config = properties.getJobs().getLock();
        this.repository = repository;
        this.lease = config.getLease();
        this.renewInterval = config.getRenewInterval();
        validate(lease, renewInterval);
        this.holderId = buildHolderId(resolveHost(System.getenv("HOSTNAME"), InetAddress::getLocalHost));
    }

    @Override
    public boolean tryAcquire(String name, Instant fireAt) {
        Instant slot = fireAt == null ? null : fireAt.truncatedTo(ChronoUnit.SECONDS);
        return repository.acquire(name, holderId, lease.toSeconds(), slot) == 1;
    }

    @Override
    public boolean renew(String name) {
        return repository.renew(name, holderId, lease.toSeconds()) == 1;
    }

    @Override
    public void release(String name) {
        try {
            repository.release(name, holderId);
        } catch (DataAccessException | TransactionException e) {
            log.warn("Could not release the lock of job '{}' on {}; it expires with its lease", name, holderId, e);
        }
    }

    @Override
    @PreDestroy
    public void releaseAll() {
        try {
            repository.releaseAll(holderId);
        } catch (DataAccessException | TransactionException e) {
            log.warn("Could not release the job locks of {}; they expire with their lease", holderId, e);
        }
    }

    @Override
    public Set<String> lockedNames() {
        return Set.copyOf(repository.findLocked());
    }

    @Override
    public String holderId() {
        return holderId;
    }

    @Override
    public Duration renewInterval() {
        return renewInterval;
    }

    private static void validate(Duration lease, Duration renewInterval) {
        if (lease == null || lease.compareTo(MIN_LEASE) < 0) {
            throw new IllegalStateException("app.jobs.lock.lease must be at least " + MIN_LEASE + ", was " + lease);
        }
        if (renewInterval == null || !renewInterval.isPositive() || renewInterval.compareTo(lease) >= 0) {
            throw new IllegalStateException("app.jobs.lock.renew-interval must be positive and shorter than "
                    + "app.jobs.lock.lease (" + lease + "), was " + renewInterval);
        }
    }

    /** The {@code HOSTNAME} env value, else the local host name, else {@code unknown}. */
    static String resolveHost(String envHostname, LocalHostLookup lookup) {
        if (envHostname != null && !envHostname.isBlank()) {
            return envHostname;
        }
        try {
            String name = lookup.get().getHostName();
            return name == null || name.isBlank() ? "unknown" : name;
        } catch (UnknownHostException e) {
            log.warn("Could not resolve the local host name for the job lock holder id", e);
            return "unknown";
        }
    }

    /** {@code <host>-<8 hex>}; a long host name is cut so the id fits the column. */
    static String buildHolderId(String host) {
        byte[] random = new byte[SUFFIX_BYTES];
        new SecureRandom().nextBytes(random);
        String suffix = "-" + HexFormat.of().formatHex(random);
        return host.substring(0, Math.min(host.length(), MAX_HOLDER_LENGTH - suffix.length())) + suffix;
    }

    /** Source of the local host address, replaceable in tests. */
    @FunctionalInterface
    interface LocalHostLookup {
        InetAddress get() throws UnknownHostException;
    }
}
