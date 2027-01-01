package com.canhlabs.funnyapp.cache;

import com.google.common.base.Ticker;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class AppCacheFactory {

    public static final String GUAVA = "guava";
    private CacheProperties cacheProperties;
    private Ticker ticker = Ticker.systemTicker();

    public AppCacheFactory() {
    }

    @Autowired
    public AppCacheFactory(CacheProperties cacheProperties) {
        this.cacheProperties = cacheProperties;
    }

    /** For tests that drive expiry with a fake clock. */
    AppCacheFactory(CacheProperties cacheProperties, Ticker ticker) {
        this.cacheProperties = cacheProperties;
        this.ticker = ticker;
    }

    public <K, V> AppCache<K, V> createCache(long ttlMinutes, long maxSize) {
        return createCache(Duration.ofMinutes(ttlMinutes), maxSize);
    }

    /** Entries expire {@code ttl} after write. */
    public <K, V> AppCache<K, V> createCache(Duration ttl, long maxSize) {
        requireGuava();
        return new GuavaAppCache<>(ttl, maxSize, ticker);
    }

    /** Entries expire {@code idle} after the last read or write. */
    public <K, V> AppCache<K, V> createAccessExpiringCache(Duration idle, long maxSize) {
        requireGuava();
        return GuavaAppCache.accessExpiring(idle, maxSize, ticker);
    }

    // Default
    public <K, V> AppCache<K, V> createDefaultCache() {
        requireGuava();
        CacheProperties.DefaultSetting defaults = cacheProperties.getDefaultSettings();
        return createCache(defaults.getTtlMinutes(), defaults.getMaxSize());
    }

    // By RAM limit (ví dụ 150MB)
    public <K, V> AppCache<K, V> createCacheByWeight(long ttlMinutes, long maxBytes) {
        requireGuava();
        return new GuavaAppCache<>(ttlMinutes, maxBytes, true);
    }

    private void requireGuava() {
        String type = cacheProperties.getType();
        if (!GUAVA.equalsIgnoreCase(type)) {
            throw new IllegalArgumentException("Unsupported type: " + type);
        }
    }

}
