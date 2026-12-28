package com.canhlabs.funnyapp.jobs.lock;

import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.repo.JobLockRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.CannotCreateTransactionException;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostgresClusterJobLockTest {

    @Mock
    private JobLockRepository repository;

    private PostgresClusterJobLock lock;

    @BeforeEach
    void setUp() {
        lock = new PostgresClusterJobLock(repository, new AppProperties());
    }

    private static AppProperties properties(Duration lease, Duration renewInterval) {
        AppProperties properties = new AppProperties();
        properties.getJobs().getLock().setLease(lease);
        properties.getJobs().getLock().setRenewInterval(renewInterval);
        return properties;
    }

    @Test
    void holderIdIsHostAndEightHexCharsAndStable() {
        assertThat(lock.holderId()).matches(".+-[0-9a-f]{8}").hasSizeLessThanOrEqualTo(128).isEqualTo(lock.holderId());
        assertThat(new PostgresClusterJobLock(repository, new AppProperties()).holderId())
                .isNotEqualTo(lock.holderId());
    }

    @Test
    void longHostNameIsCutToFitTheColumn() {
        assertThat(PostgresClusterJobLock.buildHolderId("h".repeat(200)))
                .hasSize(128)
                .matches("h{119}-[0-9a-f]{8}");
    }

    @Test
    void hostComesFromEnvironmentFirst() {
        assertThat(PostgresClusterJobLock.resolveHost("pod-1", () -> {
            throw new UnknownHostException("not used");
        })).isEqualTo("pod-1");
    }

    @Test
    void hostFallsBackToLocalHostName() {
        InetAddress address = mock(InetAddress.class);
        when(address.getHostName()).thenReturn("vm-1");

        assertThat(PostgresClusterJobLock.resolveHost(null, () -> address)).isEqualTo("vm-1");
        assertThat(PostgresClusterJobLock.resolveHost(" ", () -> address)).isEqualTo("vm-1");
    }

    @Test
    void hostFallsBackToUnknown() {
        InetAddress blank = mock(InetAddress.class);
        when(blank.getHostName()).thenReturn("");

        assertThat(PostgresClusterJobLock.resolveHost(null, () -> blank)).isEqualTo("unknown");
        assertThat(PostgresClusterJobLock.resolveHost("", () -> {
            throw new UnknownHostException("no dns");
        })).isEqualTo("unknown");
    }

    @Test
    void defaultsAreFiveMinutesAndOneHundredSeconds() {
        assertThat(new AppProperties().getJobs().getLock().getLease()).isEqualTo(Duration.ofMinutes(5));
        assertThat(lock.renewInterval()).isEqualTo(Duration.ofSeconds(100));
    }

    @Test
    void shortestAllowedLeaseIsAccepted() {
        AppProperties properties = properties(Duration.ofSeconds(30), Duration.ofSeconds(29));

        assertThatCode(() -> new PostgresClusterJobLock(repository, properties)).doesNotThrowAnyException();
    }

    @Test
    void leaseUnderThirtySecondsFailsStartup() {
        for (Duration lease : new Duration[]{Duration.ofSeconds(29), null}) {
            AppProperties properties = properties(lease, Duration.ofSeconds(10));

            assertThatThrownBy(() -> new PostgresClusterJobLock(repository, properties))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("app.jobs.lock.lease");
        }
    }

    @Test
    void renewIntervalOutsideTheLeaseFailsStartup() {
        for (Duration renew : new Duration[]{Duration.ofMinutes(5), Duration.ofMinutes(6), Duration.ZERO,
                Duration.ofSeconds(-1), null}) {
            AppProperties properties = properties(Duration.ofMinutes(5), renew);

            assertThatThrownBy(() -> new PostgresClusterJobLock(repository, properties))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("app.jobs.lock.renew-interval");
        }
    }

    @Test
    void acquirePassesLeaseSecondsAndTruncatedSlot() {
        Instant slot = Instant.parse("2026-12-28T10:05:00Z");
        when(repository.acquire("log-stats", lock.holderId(), 300L, slot)).thenReturn(1);

        assertThat(lock.tryAcquire("log-stats", slot.plusMillis(987))).isTrue();
    }

    @Test
    void manualAcquirePassesNullSlot() {
        when(repository.acquire("log-stats", lock.holderId(), 300L, null)).thenReturn(1);

        assertThat(lock.tryAcquire("log-stats", null)).isTrue();
    }

    @Test
    void acquireIsFalseWhenNoRowChanged() {
        when(repository.acquire(anyString(), anyString(), anyLong(), any())).thenReturn(0);

        assertThat(lock.tryAcquire("log-stats", null)).isFalse();
    }

    @Test
    void acquireAndRenewPropagateStoreErrors() {
        when(repository.acquire(anyString(), anyString(), anyLong(), any()))
                .thenThrow(new DataAccessResourceFailureException("down"));
        when(repository.renew(anyString(), anyString(), anyLong()))
                .thenThrow(new DataAccessResourceFailureException("down"));

        assertThatThrownBy(() -> lock.tryAcquire("log-stats", null))
                .isInstanceOf(DataAccessResourceFailureException.class);
        assertThatThrownBy(() -> lock.renew("log-stats"))
                .isInstanceOf(DataAccessResourceFailureException.class);
    }

    @Test
    void renewReportsWhetherTheLeaseIsStillOwned() {
        when(repository.renew("log-stats", lock.holderId(), 300L)).thenReturn(1, 0);

        assertThat(lock.renew("log-stats")).isTrue();
        assertThat(lock.renew("log-stats")).isFalse();
    }

    @Test
    void releaseAndReleaseAllUseTheHolderId() {
        lock.release("log-stats");
        lock.releaseAll();

        verify(repository).release("log-stats", lock.holderId());
        verify(repository).releaseAll(lock.holderId());
    }

    @Test
    void releaseSwallowsStoreErrors() {
        when(repository.release(anyString(), anyString()))
                .thenThrow(new DataAccessResourceFailureException("down"))
                .thenThrow(new CannotCreateTransactionException("no connection"));

        assertThatCode(() -> lock.release("log-stats")).doesNotThrowAnyException();
        assertThatCode(() -> lock.release("log-stats")).doesNotThrowAnyException();
    }

    @Test
    void releaseAllSwallowsStoreErrors() {
        when(repository.releaseAll(anyString()))
                .thenThrow(new DataAccessResourceFailureException("down"))
                .thenThrow(new CannotCreateTransactionException("no connection"));

        assertThatCode(() -> lock.releaseAll()).doesNotThrowAnyException();
        assertThatCode(() -> lock.releaseAll()).doesNotThrowAnyException();
    }

    @Test
    void lockedNamesReturnsTheStoreNames() {
        when(repository.findLocked()).thenReturn(List.of("log-stats", "db-backup-daily"));

        assertThat(lock.lockedNames()).containsExactlyInAnyOrder("log-stats", "db-backup-daily");
    }
}
