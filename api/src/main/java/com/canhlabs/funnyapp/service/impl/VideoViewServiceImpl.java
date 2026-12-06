package com.canhlabs.funnyapp.service.impl;

import com.canhlabs.funnyapp.cache.AppCache;
import com.canhlabs.funnyapp.service.VideoViewService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class VideoViewServiceImpl implements VideoViewService {

    private final ViewCountBuffer viewCountBuffer;
    private final AppCache<String, Boolean> dedupCache;

    public VideoViewServiceImpl(ViewCountBuffer viewCountBuffer,
                                @Qualifier("videoViewDedupCache") AppCache<String, Boolean> dedupCache) {
        this.viewCountBuffer = viewCountBuffer;
        this.dedupCache = dedupCache;
    }

    @Override
    public boolean recordView(Long videoId, String viewerKey) {
        String key = viewerKey + "|" + videoId;
        // putIfAbsent is atomic: two concurrent requests from the same viewer count once
        if (dedupCache.asMap().putIfAbsent(key, Boolean.TRUE) != null) {
            return false;
        }
        // No database work per view: the buffer writes batched counts (unknown or hidden ids are ignored there)
        viewCountBuffer.add(videoId);
        return true;
    }
}
