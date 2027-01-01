package com.canhlabs.funnyapp.cache;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlaylistCacheTest {

    private final PlaylistCache cache = new PlaylistCache(Duration.ofMinutes(10), TestCaches.factory());
    private final AtomicInteger loads = new AtomicInteger();

    @Test
    void hitLoadsOnce_negativeCachedAndInvalidateReloads() {
        Optional<Path> hit = cache.get("a", () -> { loads.incrementAndGet(); return Optional.of(Path.of("p")); });
        cache.get("a", () -> { loads.incrementAndGet(); return Optional.empty(); });
        assertThat(hit).contains(Path.of("p"));
        assertThat(loads).hasValue(1);

        cache.get("n", () -> { loads.incrementAndGet(); return Optional.empty(); });
        assertThat(cache.get("n", () -> { loads.incrementAndGet(); return Optional.of(Path.of("x")); })).isEmpty();
        assertThat(loads).hasValue(2);

        cache.invalidateAll();
        cache.get("a", () -> { loads.incrementAndGet(); return Optional.empty(); });
        assertThat(loads).hasValue(3);
    }

    @Test
    void throwingLoader_isRethrownAndNotCached() {
        assertThatThrownBy(() -> cache.get("a", () -> { throw new IllegalStateException("db"); }))
                .isInstanceOf(IllegalStateException.class).hasMessage("db");
        assertThat(cache.get("a", () -> Optional.of(Path.of("ok")))).contains(Path.of("ok"));
    }
}
