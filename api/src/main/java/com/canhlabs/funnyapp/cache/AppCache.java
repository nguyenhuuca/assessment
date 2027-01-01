package com.canhlabs.funnyapp.cache;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;

public interface AppCache<K, V> {
    void put(K key, V value);

    Optional<V> get(K key);

    void invalidate(K key);

    void invalidateAll();

    /**
     * Returns the cached value, loading it once on a miss; concurrent misses load once and a throwing loader is
     * not cached. A {@link RuntimeException} of the loader propagates as is, a checked exception is wrapped in an
     * {@link IllegalStateException}.
     */
    V get(K key, Callable<? extends V> loader);

    /** Approximate number of entries. */
    long size();

    Map<K, V> asMap();
}
