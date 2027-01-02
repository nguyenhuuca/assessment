package com.canhlabs.funnyapp.service.video;

import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ViewCountBufferTest {

    private final VideoSourceRepository repo = mock(VideoSourceRepository.class);
    private final ViewCountBuffer buffer = new ViewCountBuffer(repo);

    @Test
    void flush_writesOneUpdatePerVideoWithTheSum() {
        buffer.add(7L);
        buffer.add(7L);
        buffer.add(7L);
        buffer.add(8L);

        buffer.flush();

        verify(repo).addViewCount(7L, 3L);
        verify(repo).addViewCount(8L, 1L);
        assertThat(buffer.pendingFor(7L)).isZero();
    }

    @Test
    void flush_withNothingPending_touchesNoRow() {
        buffer.flush();
        verify(repo, never()).addViewCount(anyLong(), anyLong());
    }

    @Test
    void nullId_isIgnored() {
        buffer.add(null);
        buffer.flush();
        verify(repo, never()).addViewCount(anyLong(), anyLong());
    }

    @Test
    void failedWrite_keepsTheCountForTheNextFlush() {
        when(repo.addViewCount(7L, 2L)).thenThrow(new RuntimeException("db down")).thenReturn(1);
        buffer.add(7L);
        buffer.add(7L);

        buffer.flush();
        assertThat(buffer.pendingFor(7L)).isEqualTo(2L);
        buffer.add(7L);
        when(repo.addViewCount(7L, 3L)).thenReturn(1);
        buffer.flush();

        verify(repo).addViewCount(7L, 3L);
        assertThat(buffer.pendingFor(7L)).isZero();
    }

    @Test
    void shutdown_flushesWhatIsPending() {
        buffer.add(5L);
        buffer.flushOnShutdown();
        verify(repo, times(1)).addViewCount(5L, 1L);
    }

    @Test
    void concurrentAddsDuringFlushes_loseNothing() throws Exception {
        java.util.concurrent.atomic.AtomicLong written = new java.util.concurrent.atomic.AtomicLong();
        when(repo.addViewCount(org.mockito.ArgumentMatchers.eq(1L), anyLong())).thenAnswer(inv -> {
            written.addAndGet(inv.getArgument(1));
            return 1;
        });
        int threads = 8, perThread = 5_000;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch done = new CountDownLatch(threads);
        for (int t = 0; t < threads; t++) {
            pool.submit(() -> {
                for (int i = 0; i < perThread; i++) {
                    buffer.add(1L);
                    if (i % 500 == 0) {
                        buffer.flush();
                    }
                }
                done.countDown();
            });
        }
        assertThat(done.await(30, TimeUnit.SECONDS)).isTrue();
        pool.shutdown();
        buffer.flush();

        assertThat(written.get()).isEqualTo((long) threads * perThread);
    }
}
