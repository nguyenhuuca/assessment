package com.canhlabs.funnyapp.cache;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.slf4j.LoggerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.Optional;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class VideoCacheImplTest {

    @Mock
    private AppCache<String, byte[]> chunkCache;

    @Mock
    private StatsCache statsCache;

    private VideoCacheImpl videoCache;

    @BeforeEach
    void setUp() {
        videoCache = new VideoCacheImpl(chunkCache, statsCache, TestCaches.factory());
    }

    // ── key format ────────────────────────────────────────────────────────────

    @Test
    void putChunk_callsCachePutWithCorrectKey() {
        byte[] data = new byte[]{1, 2, 3};
        videoCache.putChunk("fileA", 0L, 99L, data);
        verify(chunkCache).put("fileA_0_99", data);
    }

    @Test
    void getCachedChunk_returnsOptionalFromCache() {
        byte[] data = new byte[]{4, 5, 6};
        when(chunkCache.get("fileB_100_199")).thenReturn(Optional.of(data));

        Optional<byte[]> result = videoCache.getCachedChunk("fileB", 100L, 199L);

        assertThat(result).isPresent().contains(data);
        verify(chunkCache).get("fileB_100_199");
    }

    @Test
    void getCachedChunk_returnsEmptyWhenNotCached() {
        when(chunkCache.get("fileC_0_50")).thenReturn(Optional.empty());

        Optional<byte[]> result = videoCache.getCachedChunk("fileC", 0L, 50L);

        assertThat(result).isEmpty();
    }

    @Test
    void invalidateChunk_callsCacheInvalidateWithCorrectKey() {
        videoCache.invalidateChunk("fileD", 200L, 399L);
        verify(chunkCache).invalidate("fileD_200_399");
    }

    // ── getOrLoadChunk ────────────────────────────────────────────────────────

    @Test
    @SuppressWarnings("unchecked")
    void getOrLoadChunk_delegatesToCacheGetWithLoader() throws Exception {
        byte[] data = new byte[]{7, 8, 9};
        Callable<byte[]> loader = () -> data;
        when(chunkCache.get(eq("fileE_0_100"), any(Callable.class))).thenReturn(data);

        byte[] result = videoCache.getOrLoadChunk("fileE", 0L, 100L, loader);

        assertThat(result).isEqualTo(data);
        verify(chunkCache).get(eq("fileE_0_100"), any(Callable.class));
    }

    // ── invalidateAllChunks ───────────────────────────────────────────────────

    @Test
    void invalidateAllChunks_callsInvalidateAllAndClearsCounter() {
        // Prime the access counter by calling getChunkStream on a miss
        when(chunkCache.get("fileF_0_50")).thenReturn(Optional.empty());
        try {
            videoCache.getChunkStream("fileF", 0L, 50L, () -> new ByteArrayInputStream(new byte[]{1}));
        } catch (Exception ignored) {
            // not the focus of this test
        }

        videoCache.invalidateAllChunks();

        verify(chunkCache).invalidateAll();
        // After invalidateAllChunks the counter is cleared; a subsequent miss
        // should start the hit count from 1 again (not continue from before).
        when(chunkCache.get("fileF_0_50")).thenReturn(Optional.empty());
        videoCache.getChunkStream("fileF", 0L, 50L, () -> new ByteArrayInputStream(new byte[]{1}));
        // No put expected — hit count is only 1
        verify(chunkCache, never()).put(eq("fileF_0_50"), any());
    }

    // ── getChunkStream – cache HIT ────────────────────────────────────────────

    @Test
    void getChunkStream_cacheHit_returnsByteArrayInputStream() throws Exception {
        byte[] cached = new byte[]{10, 20, 30};
        when(chunkCache.get("fileG_0_100")).thenReturn(Optional.of(cached));

        InputStream result = videoCache.getChunkStream("fileG", 0L, 100L, () -> {
            throw new AssertionError("loader must not be called on cache hit");
        });

        assertThat(result).isInstanceOf(ByteArrayInputStream.class);
        byte[] actual = result.readAllBytes();
        assertThat(actual).isEqualTo(cached);
        verify(statsCache).recordHit("fileG");
    }

    // ── getChunkStream – cache MISS ───────────────────────────────────────────

    @Test
    void getChunkStream_cacheMiss_callsLoaderAndReturnsStream() throws Exception {
        byte[] loaded = new byte[]{11, 22, 33};
        when(chunkCache.get("fileH_50_150")).thenReturn(Optional.empty());

        InputStream result = videoCache.getChunkStream("fileH", 50L, 150L, () -> new ByteArrayInputStream(loaded));

        byte[] actualLoaded = result.readAllBytes();
        assertThat(actualLoaded).isEqualTo(loaded);
        // start != 0 so no put even after many calls
        verify(chunkCache, never()).put(any(), any());
    }

    // ── getChunkStream – loader throws ───────────────────────────────────────

    @Test
    void getChunkStream_loaderThrowsException_wrapsInRuntimeException() {
        when(chunkCache.get("fileI_0_100")).thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                videoCache.getChunkStream("fileI", 0L, 100L, () -> {
                    throw new Exception("disk error");
                })
        )
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("fileI_0_100")
                .hasCauseInstanceOf(Exception.class);
    }

    // ── getChunkStream – threshold caching ───────────────────────────────────

    @Test
    void getChunkStream_startZero_cachesAfterFifthHit() throws Exception {
        byte[] data = new byte[]{1, 2, 3};
        // Always return cache miss so all 5 calls go through the loader
        when(chunkCache.get("fileJ_0_500")).thenReturn(Optional.empty());

        Callable<InputStream> loader = () -> new ByteArrayInputStream(data);

        // First 4 hits – must NOT trigger put
        for (int i = 0; i < 4; i++) {
            videoCache.getChunkStream("fileJ", 0L, 500L, loader);
        }
        verify(chunkCache, never()).put(any(), any());

        // 5th hit – must trigger put
        videoCache.getChunkStream("fileJ", 0L, 500L, loader);
        verify(chunkCache, times(1)).put("fileJ_0_500", data);
    }

    @Test
    void getChunkStream_startNotZero_doesNotCacheEvenAfterFifthHit() throws Exception {
        byte[] data = new byte[]{1, 2, 3};
        when(chunkCache.get("fileK_100_600")).thenReturn(Optional.empty());

        Callable<InputStream> loader = () -> new ByteArrayInputStream(data);

        // 5+ hits – must NEVER put because start != 0
        for (int i = 0; i < 6; i++) {
            videoCache.getChunkStream("fileK", 100L, 600L, loader);
        }
        verify(chunkCache, never()).put(any(), any());
    }

    @Test
    void invalidateFile_removesOnlyChunksOfThatFile() {
        java.util.Map<String, byte[]> map = new java.util.concurrent.ConcurrentHashMap<>();
        map.put("abc_0_99", new byte[]{1});
        map.put("abc_100_199", new byte[]{2});
        map.put("abc_x_0_99", new byte[]{3}); // another Drive id that starts with "abc_"
        map.put("other_0_99", new byte[]{4});
        when(chunkCache.asMap()).thenReturn(map);

        videoCache.invalidateFile("abc");

        assertThat(map).containsOnlyKeys("abc_x_0_99", "other_0_99");
    }

    // ── disk stream ownership and bounded counter ─────────────────────────────

    private static final class TrackedStream extends ByteArrayInputStream {
        boolean closed;

        TrackedStream(byte[] data) {
            super(data);
        }

        @Override
        public void close() throws java.io.IOException {
            closed = true;
            super.close();
        }
    }

    @Test
    void getChunkStream_missNotEligible_returnsDiskStreamItself() throws Exception {
        TrackedStream disk = new TrackedStream(new byte[]{1, 2, 3});
        when(chunkCache.get("fileL_100_200")).thenReturn(Optional.empty());

        InputStream result = videoCache.getChunkStream("fileL", 100L, 200L, () -> disk);

        assertThat(result).isSameAs(disk);
        assertThat(disk.closed).isFalse();
        result.close();
        assertThat(disk.closed).isTrue();
    }

    @Test
    void getChunkStream_missEligible_cachesBytesAndClosesDiskStream() throws Exception {
        byte[] data = new byte[]{4, 5, 6};
        TrackedStream disk = new TrackedStream(data);
        when(chunkCache.get("fileM_0_9")).thenReturn(Optional.empty());
        for (int i = 0; i < 4; i++) {
            videoCache.getChunkStream("fileM", 0L, 9L, () -> new ByteArrayInputStream(data));
        }

        InputStream result = videoCache.getChunkStream("fileM", 0L, 9L, () -> disk);

        assertThat(disk.closed).isTrue();
        assertThat(result).isInstanceOf(ByteArrayInputStream.class).isNotSameAs(disk);
        assertThat(result.readAllBytes()).isEqualTo(data);
        verify(chunkCache).put("fileM_0_9", data);
    }

    @Test
    void getChunkStream_accessCounterStaysBounded() throws Exception {
        for (int i = 0; i < VideoCacheImpl.COUNTER_MAX_SIZE + 2_000; i++) {
            videoCache.getChunkStream("fileN", 1000L + i, 2000L + i, () -> new ByteArrayInputStream(new byte[0]));
        }

        assertThat(videoCache.accessCounterSize()).isLessThanOrEqualTo(VideoCacheImpl.COUNTER_MAX_SIZE);
    }

    // ── log levels the Grafana "Business Stats" board depends on ──────────────
    // Regression: PM-7 moved these to DEBUG and the cache panels went empty in prod.

    @Test
    void getChunkStream_logsCacheHitAtInfoAndMissAtWarn_forGrafana() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(VideoCacheImpl.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            when(chunkCache.get("fileL_0_10")).thenReturn(Optional.of(new byte[]{1}));
            when(chunkCache.get("fileM_50_60")).thenReturn(Optional.empty());

            videoCache.getChunkStream("fileL", 0L, 10L, () -> new ByteArrayInputStream(new byte[]{1}));
            videoCache.getChunkStream("fileM", 50L, 60L, () -> new ByteArrayInputStream(new byte[]{2}));

            assertThat(logs.list)
                    .anySatisfy(e -> {
                        assertThat(e.getFormattedMessage()).contains("[CACHE HIT]");
                        assertThat(e.getLevel()).isEqualTo(Level.INFO);
                    })
                    .anySatisfy(e -> {
                        assertThat(e.getFormattedMessage()).contains("[MISS]");
                        assertThat(e.getLevel()).isEqualTo(Level.WARN);
                    });
        } finally {
            logger.detachAppender(logs);
        }
    }
}
