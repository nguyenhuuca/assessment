package com.canhlabs.funnyapp.service.impl;

import com.canhlabs.funnyapp.cache.FeedCache;
import com.canhlabs.funnyapp.cache.VideoCache;
import com.canhlabs.funnyapp.entity.VideoSource;
import com.canhlabs.funnyapp.enums.VideoStatus;
import com.canhlabs.funnyapp.enums.VideoVisibility;
import com.canhlabs.funnyapp.streaming.StreamChunkResult;
import com.canhlabs.funnyapp.dto.video.VideoDto;
import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import com.canhlabs.funnyapp.service.ChatGptService;
import com.canhlabs.funnyapp.service.HlsPlaybackService;
import com.canhlabs.funnyapp.service.StreamVideoService;
import com.canhlabs.funnyapp.service.VideoCategoryService;
import com.canhlabs.funnyapp.service.VideoStorageService;
import io.opentelemetry.instrumentation.annotations.WithSpan;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
public class StreamVideoServiceImpl implements StreamVideoService {

    private VideoSourceRepository videoSourceRepository;
    private VideoStorageService videoStorageService;
    private ChatGptService chatGptService;
    private VideoCache videoCache;
    private HlsPlaybackService hlsPlaybackService;
    private FeedCache feedCache;
    private VideoCategoryService videoCategoryService;

    @Autowired
    public void injectVideoCategoryService(VideoCategoryService videoCategoryService) {
        this.videoCategoryService = videoCategoryService;
    }

    @Autowired
    public void injectFeedCache(FeedCache feedCache) {
        this.feedCache = feedCache;
    }

    @Autowired
    public void injectHlsPlaybackService(HlsPlaybackService hlsPlaybackService) {
        this.hlsPlaybackService = hlsPlaybackService;
    }

    @Autowired
    public void injectVideoCacheStore(VideoCache videoCache) {
        this.videoCache = videoCache;
    }

    @Autowired
    public void injectChatGptService(ChatGptService chatGptService) {
        this.chatGptService = chatGptService;
    }

    @Autowired
    public void injectCacheService(VideoStorageService videoStorageService) {
        this.videoStorageService = videoStorageService;
    }

    @Autowired
    public void injectRepo(VideoSourceRepository videoSourceRepository) {
        this.videoSourceRepository = videoSourceRepository;
    }

    @WithSpan
    @Override
    public StreamChunkResult getPartialFileUsingRAF(String fileId, long start, long end) {
        InputStream stream = videoCache.getChunkStream(fileId, start, end, () -> {
            log.debug("Cache miss: fetching {} ({} - {}) from disk", fileId, start, end);
            return videoStorageService.getFileRangeFromDisk(fileId, start, end);
        });

        return StreamChunkResult.builder()
                .stream(stream)
                .actualStart(start)
                .actualEnd(end)
                .build();
    }

    @WithSpan
    @Override
    public long getFileSize(String fileId) throws IOException {
        return videoStorageService.getFileSizeFromDisk(fileId);
    }

    @WithSpan
    @Override
    public List<VideoDto> getVideosToStream() {
        boolean hlsEnabled = hlsPlaybackService.hlsEnabled();
        return feedCache.get(hlsEnabled, () -> {
            Map<Long, String> slugs = videoCategoryService.activeSlugs();
            return videoSourceRepository
                    .findAllByVisibilityAndStatusOrderByPriorityDescCreatedAtDesc(VideoVisibility.FEED, VideoStatus.PUBLISHED).stream()
                    .map(v -> withCategory(toDto(v, hlsEnabled), v, slugs))
                    .toList();
        });
    }

    @WithSpan
    @Override
    public VideoDto getVideoById(Long id) {
        return findPublicVideo(id).orElseThrow(() -> new IllegalArgumentException("Video not found with id: " + id));
    }

    @WithSpan
    @Override
    public Optional<VideoDto> findPublicVideo(Long id) {
        // hidden / PENDING / FLAGGED videos answer exactly like a missing one (deep links included)
        return videoSourceRepository.findById(id)
                .filter(v -> v.getVisibility() != VideoVisibility.HIDDEN && v.getStatus() == VideoStatus.PUBLISHED)
                .map(v -> withCategory(toDto(v, hlsPlaybackService.hlsEnabled()), v,
                        v.getCategoryId() == null ? Map.of() : videoCategoryService.activeSlugs()));
    }

    @WithSpan
    @Override
    public VideoDto getVideoBySourceId(String sourceId) {
        VideoSource source = videoSourceRepository.findBySourceId(sourceId)
                .orElseThrow(() -> new IllegalArgumentException("Video not found with sourceId: " + sourceId));
        return toDto(source, hlsPlaybackService.hlsEnabled());
    }

    @WithSpan
    @Override
    public void updateDesc() {
        // Poem descriptions turned off (owner, 2026-12-13): the make-poem job no longer calls ChatGPT.
        // Uncomment to generate a poem for every video with an empty description again.
        // List<VideoSource> sources = videoSourceRepository.findAllByDescIsNullOrDesc("");
        // for (VideoSource source : sources) {
        //     String desc = chatGptService.makePoem(source.getTitle());
        //     source.setDesc(desc);
        //     videoSourceRepository.save(source);
        //     feedCache.invalidate();
        //     log.info("Updated description for video ID: {}", source.getId());
        // }
        log.info("updateDesc: poem descriptions are turned off, nothing to do");
    }

    /** One category lookup per feed load, not per row (ADR-0048). */
    private static VideoDto withCategory(VideoDto dto, VideoSource source, Map<Long, String> slugs) {
        if (source.getCategoryId() != null) {
            dto.setCategory(slugs.get(source.getCategoryId()));
        }
        return dto;
    }

    VideoDto toDto(VideoSource source, boolean hlsEnabled) {
        return Converter.toVideoDto(source, hlsEnabled);
    }
}
