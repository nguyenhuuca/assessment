package com.canhlabs.funnyapp;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Keeps the cache implementation swappable: only {@code GuavaAppCache} may touch Guava's cache API, everything else
 * goes through {@code AppCacheFactory} / {@code AppCache}.
 */
class CacheBuilderUsageTest {

    private static final Path SRC = Path.of("src", "main", "java");
    private static final Path ALLOWED = SRC.resolve(Path.of("com", "canhlabs", "funnyapp", "cache", "GuavaAppCache.java"));
    private static final Pattern GUAVA_CACHE = Pattern.compile("CacheBuilder|com\\.google\\.common\\.cache");

    @Test
    void onlyGuavaAppCacheUsesTheGuavaCacheApi() throws IOException {
        assertThat(ALLOWED).as("the allowed file moved: update this guard").exists();

        List<String> offenders = new ArrayList<>();
        try (Stream<Path> files = Files.walk(SRC)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java") && !f.equals(ALLOWED)).toList()) {
                if (GUAVA_CACHE.matcher(Files.readString(file)).find()) {
                    offenders.add(file.toString());
                }
            }
        }

        assertThat(offenders)
                .as("create caches with AppCacheFactory (AppCache interface), not Guava's CacheBuilder")
                .isEmpty();
    }
}
