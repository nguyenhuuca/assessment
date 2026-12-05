package com.canhlabs.funnyapp.cache;

import com.canhlabs.funnyapp.dto.collection.CollectionDto;
import com.canhlabs.funnyapp.dto.video.VideoDto;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Library caches read by guests and non-admin users: the public collection list and the video pages of PUBLIC
 * collections (private collections are never stored). Every collection write that touches a public collection calls
 * {@link #invalidateAll()}, and so does every catalog change through {@link FeedCache#invalidate()} (video status,
 * visibility, delete, title, priority, HLS ready…). The TTL ({@code app.cache.collections-ttl}, default 10 minutes)
 * is only a safety net for a missed path.
 */
@Component
public class CollectionCache {

    private static final String PUBLIC_KEY = "public";
    private static final int MAX_VIDEO_PAGES = 2000;

    private final Cache<String, List<CollectionDto>> publicList;
    private final Cache<String, Page<VideoDto>> videoPages;

    public CollectionCache(@Value("${app.cache.collections-ttl:10m}") Duration ttl, FeedCache feedCache) {
        this.publicList = CacheBuilder.newBuilder().expireAfterWrite(ttl).maximumSize(1).build();
        this.videoPages = CacheBuilder.newBuilder().expireAfterWrite(ttl).maximumSize(MAX_VIDEO_PAGES).build();
        // FeedCache already runs its listeners after commit
        feedCache.onInvalidate(this::clear);
    }

    public Optional<List<CollectionDto>> publicList() {
        return Optional.ofNullable(publicList.getIfPresent(PUBLIC_KEY));
    }

    public void putPublicList(List<CollectionDto> list) {
        publicList.put(PUBLIC_KEY, List.copyOf(list));
    }

    public Optional<Page<VideoDto>> videoPage(String key) {
        return Optional.ofNullable(videoPages.getIfPresent(key));
    }

    /** Only call for a PUBLIC collection: the page is served to anyone. */
    public void putVideoPage(String key, Page<VideoDto> page) {
        videoPages.put(key, page);
    }

    /** Drops every entry, after commit when a transaction is active. */
    public void invalidateAll() {
        AfterCommit.run(this::clear);
    }

    private void clear() {
        publicList.invalidateAll();
        videoPages.invalidateAll();
    }
}
