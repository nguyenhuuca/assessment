package com.canhlabs.funnyapp.cache;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.util.concurrent.UncheckedExecutionException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;

/**
 * Cache of the HLS playlist lookup ({@code fileId -> servable playlist path}), including negative answers, so a
 * burst of requests does not hit the database. Every write that changes servability calls {@link #invalidateAll()};
 * the TTL ({@code app.cache.playlist-ttl}, default 10 minutes) is only a safety net for a missed path.
 */
@Component
public class PlaylistCache {

    private static final int MAX_SIZE = 2000;

    private final Cache<String, Optional<Path>> cache;

    public PlaylistCache(@Value("${app.cache.playlist-ttl:10m}") Duration ttl) {
        this.cache = CacheBuilder.newBuilder()
                .expireAfterWrite(ttl)
                .maximumSize(MAX_SIZE)
                .build();
    }

    /**
     * @return the cached answer for the file id; concurrent misses load once. A throwing loader is not cached.
     */
    public Optional<Path> get(String fileId, Supplier<Optional<Path>> loader) {
        try {
            return cache.get(fileId, loader::get);
        } catch (UncheckedExecutionException | ExecutionException e) {
            if (e.getCause() instanceof RuntimeException re) {
                throw re;
            }
            throw new IllegalStateException(e.getCause());
        }
    }

    /** Drops every entry, after commit when a transaction is active. */
    public void invalidateAll() {
        AfterCommit.run(cache::invalidateAll);
    }
}
