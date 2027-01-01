package com.canhlabs.funnyapp.cache;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.function.Supplier;

/**
 * Short-lived cache of the viewer-independent part of a reaction summary, keyed by video id. A missing or hidden
 * video is cached too ({@code exists = false}), so repeated requests for it cost no query. React and unreact evict
 * one video; any change to a video's status, visibility or existence, or to a user, drops everything.
 */
@Component
public class ReactionSummaryCache {

    private static final int MAX_SIZE = 5000;

    /** The shared part of a summary: whether the video is publicly visible, and its reaction totals. */
    public record Summary(boolean exists, long likeCount, long dislikeCount) {
    }

    private final AppCache<Long, Summary> cache;

    public ReactionSummaryCache(@Value("${app.cache.reaction-ttl:60s}") Duration ttl, AppCacheFactory cacheFactory) {
        this.cache = cacheFactory.createCache(ttl, MAX_SIZE);
    }

    /**
     * @return the cached summary; concurrent misses load once. A throwing loader is not cached.
     */
    public Summary get(Long videoId, Supplier<Summary> loader) {
        return cache.get(videoId, loader::get);
    }

    /** Drops one video, after commit when a transaction is active. */
    public void evict(Long videoId) {
        AfterCommit.run(() -> cache.invalidate(videoId));
    }

    /** Drops every entry, after commit when a transaction is active. */
    public void invalidateAll() {
        AfterCommit.run(cache::invalidateAll);
    }
}
