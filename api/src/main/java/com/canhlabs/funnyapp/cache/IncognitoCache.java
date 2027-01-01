package com.canhlabs.funnyapp.cache;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.function.Supplier;

/**
 * Short-lived cache of {@code user_settings.incognito_mode} (userId -> flag), read on every watch ping. Entries
 * expire 60 s after write; every settings save and account delete evicts the user, after commit when a
 * transaction is active.
 */
@Component
public class IncognitoCache {

    static final long TTL_SECONDS = 60;
    private static final int MAX_SIZE = 10_000;

    private final AppCache<Long, Boolean> cache;

    public IncognitoCache(AppCacheFactory cacheFactory) {
        this.cache = cacheFactory.createCache(Duration.ofSeconds(TTL_SECONDS), MAX_SIZE);
    }

    public boolean get(Long userId, Supplier<Boolean> loader) {
        return cache.get(userId, loader::get);
    }

    public void evict(Long userId) {
        if (userId != null) {
            AfterCommit.run(() -> cache.invalidate(userId));
        }
    }
}
