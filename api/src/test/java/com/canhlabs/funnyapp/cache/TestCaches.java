package com.canhlabs.funnyapp.cache;

/** A real {@link AppCacheFactory} configured like production ({@code cache.type=guava}). */
public final class TestCaches {

    private TestCaches() {
    }

    public static AppCacheFactory factory() {
        CacheProperties properties = new CacheProperties();
        properties.setType(AppCacheFactory.GUAVA);
        return new AppCacheFactory(properties);
    }
}
