package com.canhlabs.funnyapp.cache;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReactionSummaryCacheTest {

    private final ReactionSummaryCache cache = new ReactionSummaryCache(Duration.ofSeconds(60), TestCaches.factory());

    @Test
    void get_loadsOnceThenServesFromCache() {
        AtomicInteger loads = new AtomicInteger();
        cache.get(1L, () -> {
            loads.incrementAndGet();
            return new ReactionSummaryCache.Summary(true, 2, 3);
        });
        ReactionSummaryCache.Summary again = cache.get(1L, () -> {
            loads.incrementAndGet();
            return new ReactionSummaryCache.Summary(true, 9, 9);
        });
        assertThat(loads).hasValue(1);
        assertThat(again.likeCount()).isEqualTo(2);
    }

    @Test
    void evict_dropsOnlyThatVideo() {
        cache.get(1L, () -> new ReactionSummaryCache.Summary(true, 1, 0));
        cache.get(2L, () -> new ReactionSummaryCache.Summary(true, 1, 0));
        cache.evict(1L);
        assertThat(cache.get(1L, () -> new ReactionSummaryCache.Summary(true, 7, 0)).likeCount()).isEqualTo(7);
        assertThat(cache.get(2L, () -> new ReactionSummaryCache.Summary(true, 7, 0)).likeCount()).isEqualTo(1);
    }

    @Test
    void invalidateAll_runsAfterCommitWhenTransactionActive() {
        cache.get(1L, () -> new ReactionSummaryCache.Summary(true, 1, 0));
        TransactionSynchronizationManager.initSynchronization();
        try {
            cache.invalidateAll();
            assertThat(cache.get(1L, () -> new ReactionSummaryCache.Summary(true, 7, 0)).likeCount()).isEqualTo(1);
            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        assertThat(cache.get(1L, () -> new ReactionSummaryCache.Summary(true, 7, 0)).likeCount()).isEqualTo(7);
    }

    @Test
    void get_throwingLoaderIsNotCached() {
        assertThatThrownBy(() -> cache.get(1L, () -> {
            throw new IllegalArgumentException("boom");
        })).isInstanceOf(IllegalArgumentException.class);
        assertThat(cache.get(1L, () -> new ReactionSummaryCache.Summary(true, 4, 0)).likeCount()).isEqualTo(4);
    }
}
