package com.canhlabs.funnyapp.service.video;

import com.canhlabs.funnyapp.cache.AppCache;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class VideoViewServiceImplTest {

    private ViewCountBuffer buffer;
    private VideoViewServiceImpl service;

    @BeforeEach
    void setUp() {
        buffer = mock(ViewCountBuffer.class);
        service = new VideoViewServiceImpl(buffer, new MapCache());
    }

    @Test
    void firstView_isBuffered_noDatabaseWork() {
        assertThat(service.recordView(7L, "IP:1.1.1.1")).isTrue();
        verify(buffer).add(7L);
    }

    @Test
    void sameViewerSameVideo_countedOnceInWindow() {
        service.recordView(7L, "IP:1.1.1.1");
        assertThat(service.recordView(7L, "IP:1.1.1.1")).isFalse();
        verify(buffer, times(1)).add(7L);
    }

    @Test
    void otherViewerOrOtherVideo_countedSeparately() {
        service.recordView(7L, "IP:1.1.1.1");
        service.recordView(7L, "USER:a@x.com");
        service.recordView(8L, "IP:1.1.1.1");
        verify(buffer, times(2)).add(7L);
        verify(buffer, times(1)).add(8L);
        verify(buffer, never()).add(9L);
    }

    /** Minimal AppCache over a ConcurrentHashMap (the Guava impl is package-private). */
    private static final class MapCache implements AppCache<String, Boolean> {
        @Override
        public long size() {
            return asMap().size();
        }

        private final ConcurrentHashMap<String, Boolean> map = new ConcurrentHashMap<>();
        @Override public void put(String k, Boolean v) { map.put(k, v); }
        @Override public Optional<Boolean> get(String k) { return Optional.ofNullable(map.get(k)); }
        @Override public void invalidate(String k) { map.remove(k); }
        @Override public void invalidateAll() { map.clear(); }
        @Override public Boolean get(String k, Callable<? extends Boolean> loader) { return map.get(k); }
        @Override public Map<String, Boolean> asMap() { return map; }
    }
}
