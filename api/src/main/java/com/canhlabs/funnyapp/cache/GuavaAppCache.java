package com.canhlabs.funnyapp.cache;

import com.google.common.base.Ticker;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.util.concurrent.UncheckedExecutionException;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * Implementation of AppCache using Guava Cache.
 * Supports TTL, maximum size, and weight-based eviction.
 *
 * @param <K> Type of keys maintained by this cache
 * @param <V> Type of mapped values
 */
class GuavaAppCache<K, V> implements AppCache<K, V> {

    private final Cache<K, V> cache;

    public GuavaAppCache(long ttlMinutes, long maxSize) {
        this(Duration.ofMinutes(ttlMinutes), maxSize, Ticker.systemTicker());
    }

    /** Entries expire {@code ttl} after write. */
    GuavaAppCache(Duration ttl, long maxSize, Ticker ticker) {
        this(CacheBuilder.newBuilder()
                .expireAfterWrite(ttl)
                .maximumSize(maxSize)
                .ticker(ticker)
                .build());
    }

    private GuavaAppCache(Cache<K, V> cache) {
        this.cache = cache;
    }

    /** Entries expire {@code idle} after the last read or write. */
    static <K, V> GuavaAppCache<K, V> accessExpiring(Duration idle, long maxSize, Ticker ticker) {
        return new GuavaAppCache<>(CacheBuilder.newBuilder()
                .expireAfterAccess(idle)
                .maximumSize(maxSize)
                .ticker(ticker)
                .<K, V>build());
    }

    // ✅ Constructor theo RAM (maximumWeight, bytes)
    public GuavaAppCache(long ttlMinutes, long maxWeightInBytes, boolean useWeight) {
        this.cache = CacheBuilder.newBuilder()
                .expireAfterWrite(ttlMinutes, TimeUnit.MINUTES)
                .maximumWeight(maxWeightInBytes)
                .weigher((K key, V value) -> {
                    if (value instanceof byte[]) {
                        return ((byte[]) value).length;
                    }
                    return 1; // fallback
                })
                .build();
    }


    public GuavaAppCache(long ttlMinutes, long maxWeightInBytes, long maxSize) {
        this.cache = CacheBuilder.newBuilder()
                .expireAfterWrite(ttlMinutes, TimeUnit.MINUTES)
                .maximumWeight(maxWeightInBytes)
                .weigher((K key, V value) -> {
                    if (value instanceof byte[]) {
                        return ((byte[]) value).length;
                    }
                    return 1; // fallback
                })
                .build();
    }

    @Override
    public void put(K key, V value) {
        cache.put(key, value);
    }

    @Override
    public Optional<V> get(K key) {
        return Optional.ofNullable(cache.getIfPresent(key));
    }

    @Override
    public void invalidate(K key) {
        cache.invalidate(key);
    }

    @Override
    public void invalidateAll() {
        cache.invalidateAll();
    }

    @Override
    public V get(K key, Callable<? extends V> loader) {
        try {
            return cache.get(key, loader);
        } catch (UncheckedExecutionException | ExecutionException e) {
            if (e.getCause() instanceof RuntimeException re) {
                throw re;
            }
            throw new IllegalStateException(e.getCause());
        }
    }

    @Override
    public long size() {
        return cache.size();
    }

    @Override
    public Map<K, V> asMap() {
        return cache.asMap();
    }

}
