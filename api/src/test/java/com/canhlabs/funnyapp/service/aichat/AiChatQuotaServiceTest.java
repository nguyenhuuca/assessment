package com.canhlabs.funnyapp.service.aichat;

import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.entity.AiChatUsage;
import com.canhlabs.funnyapp.exception.CustomException;
import com.canhlabs.funnyapp.repo.AiChatUsageRepository;
import com.canhlabs.funnyapp.service.user.FeatureFlagService;
import com.canhlabs.funnyapp.utils.AppConstant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiChatQuotaServiceTest {

    /** 2026-12-09 10:00 in Asia/Ho_Chi_Minh. */
    private static final Instant NOW = Instant.parse("2026-12-09T03:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 9);
    private static final LocalDate MONTH = LocalDate.of(2026, 12, 1);

    private AppProperties props;
    private AiChatUsageRepository repo;
    private FeatureFlagService flags;
    private MutableClock clock;
    private AiChatQuotaService service;
    private final UserDetailDto user = UserDetailDto.builder().id(7L).email("u@x.com").role("USER").build();

    @BeforeEach
    void setUp() {
        props = new AppProperties();
        props.getAiChat().setEnabled(true);
        repo = mock(AiChatUsageRepository.class);
        flags = mock(FeatureFlagService.class);
        when(flags.isEnabled(AppConstant.Flags.AI_VIDEO_CHAT, false)).thenReturn(true);
        when(repo.monthCostMicroUsd(MONTH)).thenReturn(0L);
        when(repo.findByUserAndDate(anyLong(), any())).thenReturn(Optional.empty());
        clock = new MutableClock(NOW);
        service = new AiChatQuotaService(props, repo, flags, clock);
    }

    private void usage(int messages) {
        AiChatUsage u = new AiChatUsage();
        u.setMessages(messages);
        when(repo.findByUserAndDate(7L, TODAY)).thenReturn(Optional.of(u));
    }

    private CustomException failure() {
        Throwable t = org.assertj.core.api.Assertions.catchThrowable(() -> service.checkCanStart(user));
        assertThat(t).isInstanceOf(CustomException.class);
        return (CustomException) t;
    }

    @Test
    void status_enabledWithUsageAndResetAtVnMidnight() {
        usage(3);
        QuotaStatus s = service.status(user);
        assertThat(s.enabled()).isTrue();
        assertThat(s.exempt()).isFalse();
        assertThat(s.limit()).isEqualTo(20);
        assertThat(s.used()).isEqualTo(3);
        assertThat(s.remaining()).isEqualTo(17);
        assertThat(s.resetsAt().toString()).isEqualTo("2026-12-10T00:00+07:00");
    }

    @Test
    void status_flagFalse_disabled() {
        when(flags.isEnabled(AppConstant.Flags.AI_VIDEO_CHAT, false)).thenReturn(false);
        assertThat(service.status(user).enabled()).isFalse();
    }

    @Test
    void status_killSwitchOff_disabled() {
        props.getAiChat().setEnabled(false);
        assertThat(service.status(user).enabled()).isFalse();
    }

    @Test
    void status_capReached_disabled() {
        when(repo.monthCostMicroUsd(MONTH)).thenReturn(10_000_000L);
        assertThat(service.status(user).enabled()).isFalse();
    }

    @Test
    void status_adminIsExempt_andSuperAdminToo() {
        assertThat(service.status(UserDetailDto.builder().id(1L).role("ADMIN").build()).exempt()).isTrue();
        assertThat(service.status(UserDetailDto.builder().id(1L).role("SUPER_ADMIN").build()).exempt()).isTrue();
    }

    @Test
    void status_remainingNeverNegative() {
        usage(25);
        assertThat(service.status(user).remaining()).isZero();
    }

    @Test
    void checkCanStart_flagFalse_403() {
        when(flags.isEnabled(AppConstant.Flags.AI_VIDEO_CHAT, false)).thenReturn(false);
        CustomException e = failure();
        assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(e.getMessageKey()).isEqualTo("error.aiChat.notEnabled");
    }

    @Test
    void checkCanStart_killSwitch_503() {
        props.getAiChat().setEnabled(false);
        CustomException e = failure();
        assertThat(e.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(e.getMessageKey()).isEqualTo("error.aiChat.disabled");
    }

    @Test
    void checkCanStart_capReached_503() {
        when(repo.monthCostMicroUsd(MONTH)).thenReturn(10_000_000L);
        assertThat(failure().getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void checkCanStart_globalStreamsFull_503_andFreesAgain() {
        props.getAiChat().setMaxStreams(2);
        service.tryStartStream();
        service.tryStartStream();
        assertThat(failure().getMessageKey()).isEqualTo("error.aiChat.disabled");
        service.streamEnded();
        service.checkCanStart(user);
    }

    @Test
    void tryStartStream_neverExceedsMax_underConcurrentStarts() throws Exception {
        props.getAiChat().setMaxStreams(5);
        for (int i = 0; i < 4; i++) {
            assertThat(service.tryStartStream()).isTrue();
        }
        int racers = 16;
        var ready = new java.util.concurrent.CountDownLatch(racers);
        var go = new java.util.concurrent.CountDownLatch(1);
        var won = new java.util.concurrent.atomic.AtomicInteger();
        java.util.List<Thread> threads = new java.util.ArrayList<>();
        for (int i = 0; i < racers; i++) {
            threads.add(Thread.startVirtualThread(() -> {
                ready.countDown();
                try {
                    go.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                if (service.tryStartStream()) {
                    won.incrementAndGet();
                }
            }));
        }
        ready.await();
        go.countDown();
        for (Thread t : threads) {
            t.join();
        }

        assertThat(won.get()).isEqualTo(1);
        assertThat(service.tryStartStream()).isFalse();
        service.streamEnded();
        assertThat(service.tryStartStream()).isTrue();
    }

    @Test
    void streamEnded_neverGoesNegative() {
        props.getAiChat().setMaxStreams(1);
        service.streamEnded();
        service.checkCanStart(user);
        service.tryStartStream();
        assertThat(failure().getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void lock_heldGives409_andReleased() {
        assertThat(service.tryLock(7L)).isTrue();
        assertThat(service.tryLock(7L)).isFalse();
        assertThat(service.tryLock(8L)).isTrue();
        CustomException e = failure();
        assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(e.getMessageKey()).isEqualTo("error.aiChat.busy");

        service.unlock(7L);
        service.checkCanStart(user);
        assertThat(service.tryLock(7L)).isTrue();
    }

    @Test
    void dailyLimit_20thAllowed_21stRefusedWithResetsAt() {
        usage(19);
        service.checkCanStart(user);

        usage(20);
        CustomException e = failure();
        assertThat(e.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(e.getMessageKey()).isEqualTo("error.aiChat.dailyLimit");
        assertThat(e.getArgs()).containsExactly("2026-12-10T00:00:00+07:00");
    }

    @Test
    void dailyLimit_adminNeverRefused() {
        UserDetailDto admin = UserDetailDto.builder().id(7L).role("ADMIN").build();
        usage(500);
        service.checkCanStart(admin);
    }

    @Test
    void dayBoundaryUsesVietnamTime() {
        // 2026-12-09T17:30Z is already 2026-12-10 00:30 in Ho Chi Minh
        clock.set(Instant.parse("2026-12-09T17:30:00Z"));
        service.status(user);
        verify(repo).findByUserAndDate(7L, LocalDate.of(2026, 12, 10));
    }

    @Test
    void costMicroUsd_usesPricesPerMillionTokens() {
        // 1000 in * 0.15 + 500 out * 0.60 = 150 + 300
        assertThat(service.costMicroUsd(1000, 500)).isEqualTo(450L);
        assertThat(service.costMicroUsd(0, 0)).isZero();
    }

    @Test
    void record_incrementsWithCostAndCountFlag() {
        service.record(7L, true, 1000, 500);
        verify(repo).increment(7L, TODAY, 1, 1000L, 500L, 450L);

        service.record(0L, false, 100, 0);
        verify(repo).increment(0L, TODAY, 0, 100L, 0L, 15L);
    }

    @Test
    void recordEmbedding_usesEmbeddingPriceAndNoMessageCount() {
        service.recordEmbedding(7L, 1000);
        verify(repo).increment(7L, TODAY, 0, 1000L, 0L, 20L);
    }

    @Test
    void snapshot_ignoresFeatureFlag() {
        when(flags.isEnabled(AppConstant.Flags.AI_VIDEO_CHAT, false)).thenReturn(false);
        usage(4);
        QuotaStatus s = service.snapshot(user);
        assertThat(s.enabled()).isTrue();
        assertThat(s.remaining()).isEqualTo(16);
        assertThat(service.status(user).enabled()).isFalse();
    }

    @Test
    void monthCost_cachedFor60s_thenReloaded() {
        service.status(user);
        service.status(user);
        verify(repo, times(1)).monthCostMicroUsd(MONTH);

        clock.set(NOW.plusSeconds(61));
        service.status(user);
        verify(repo, times(2)).monthCostMicroUsd(MONTH);
    }

    @Test
    void record_refreshesMonthCostCacheImmediately() {
        assertThat(service.status(user).enabled()).isTrue();
        when(repo.monthCostMicroUsd(MONTH)).thenReturn(10_000_000L);

        service.record(7L, true, 10, 10);

        assertThat(service.status(user).enabled()).isFalse();
    }

    @Test
    void monthCost_reloadedWhenMonthRollsOver() {
        service.status(user);
        clock.set(Instant.parse("2026-12-31T17:30:00Z")); // 2027-01-01 00:30 VN, within 60 s? no: same ms window irrelevant
        when(repo.monthCostMicroUsd(LocalDate.of(2027, 1, 1))).thenReturn(0L);
        service.status(user);
        verify(repo).monthCostMicroUsd(LocalDate.of(2027, 1, 1));
    }

    /** Clock whose instant can be moved by tests. */
    private static final class MutableClock extends Clock {
        private Instant now;
        private final java.time.ZoneId zone;

        MutableClock(Instant now) {
            this(now, ZoneOffset.UTC);
        }

        private MutableClock(Instant now, java.time.ZoneId zone) {
            this.now = now;
            this.zone = zone;
        }

        void set(Instant instant) {
            this.now = instant;
        }

        @Override
        public java.time.ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(java.time.ZoneId z) {
            MutableClock self = this;
            return new Clock() {
                @Override
                public java.time.ZoneId getZone() {
                    return z;
                }

                @Override
                public Clock withZone(java.time.ZoneId other) {
                    return self.withZone(other);
                }

                @Override
                public Instant instant() {
                    return self.instant();
                }
            };
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
