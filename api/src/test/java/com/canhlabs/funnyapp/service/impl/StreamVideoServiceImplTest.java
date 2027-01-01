package com.canhlabs.funnyapp.service.impl;

import com.canhlabs.funnyapp.cache.TestCaches;
import com.canhlabs.funnyapp.enums.VideoStatus;
import com.canhlabs.funnyapp.enums.VideoVisibility;
import com.canhlabs.funnyapp.cache.FeedCache;
import com.canhlabs.funnyapp.cache.VideoCache;
import com.canhlabs.funnyapp.entity.VideoSource;
import com.canhlabs.funnyapp.streaming.StreamChunkResult;
import com.canhlabs.funnyapp.dto.video.VideoDto;
import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import com.canhlabs.funnyapp.service.ChatGptService;
import com.canhlabs.funnyapp.service.HlsPlaybackService;
import com.canhlabs.funnyapp.service.VideoCategoryService;
import com.canhlabs.funnyapp.service.VideoStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StreamVideoServiceImplTest {

    private final VideoCategoryService videoCategoryService = org.mockito.Mockito.mock(VideoCategoryService.class);

    @Mock
    private VideoSourceRepository videoSourceRepository;

    @Mock
    private VideoStorageService videoStorageService;

    @Mock
    private ChatGptService chatGptService;

    @Mock
    private VideoCache videoCache;

    @Mock
    private HlsPlaybackService hlsPlaybackService;

    private StreamVideoServiceImpl streamVideoService;

    @BeforeEach
    void setUp() {
        streamVideoService = new StreamVideoServiceImpl();
        streamVideoService.injectRepo(videoSourceRepository);
        streamVideoService.injectCacheService(videoStorageService);
        streamVideoService.injectChatGptService(chatGptService);
        streamVideoService.injectVideoCacheStore(videoCache);
        streamVideoService.injectHlsPlaybackService(hlsPlaybackService);
        streamVideoService.injectFeedCache(new FeedCache(TestCaches.factory()));
        streamVideoService.injectVideoCategoryService(videoCategoryService);
    }

    // -----------------------------------------------------------------------
    // getPartialFileUsingRAF
    // -----------------------------------------------------------------------

    @Test
    void getPartialFileUsingRAF_returnsCachedStream() throws Exception {
        String fileId = "file123";
        long start = 0L;
        long end = 99L;
        byte[] data = new byte[]{1, 2, 3};
        InputStream expectedStream = new ByteArrayInputStream(data);

        when(videoCache.getChunkStream(eq(fileId), eq(start), eq(end), any(Callable.class)))
                .thenReturn(expectedStream);

        StreamChunkResult result = streamVideoService.getPartialFileUsingRAF(fileId, start, end);

        assertNotNull(result);
        assertEquals(start, result.getActualStart());
        assertEquals(end, result.getActualEnd());
        assertSame(expectedStream, result.getStream());
        verify(videoCache).getChunkStream(eq(fileId), eq(start), eq(end), any(Callable.class));
    }

    @Test
    void getPartialFileUsingRAF_cacheMissInvokesStorageService() throws Exception {
        String fileId = "fileMiss";
        long start = 10L;
        long end = 50L;
        byte[] diskData = "hello".getBytes();
        InputStream diskStream = new ByteArrayInputStream(diskData);

        // Simulate cache-miss: actually call the loader callback
        when(videoCache.getChunkStream(eq(fileId), eq(start), eq(end), any(Callable.class)))
                .thenAnswer(invocation -> {
                    Callable<InputStream> loader = invocation.getArgument(3);
                    return loader.call();
                });
        when(videoStorageService.getFileRangeFromDisk(fileId, start, end)).thenReturn(diskStream);

        StreamChunkResult result = streamVideoService.getPartialFileUsingRAF(fileId, start, end);

        assertNotNull(result);
        assertEquals(start, result.getActualStart());
        assertEquals(end, result.getActualEnd());
        assertSame(diskStream, result.getStream());
        verify(videoStorageService).getFileRangeFromDisk(fileId, start, end);
    }

    // -----------------------------------------------------------------------
    // getFileSize
    // -----------------------------------------------------------------------

    @Test
    void getFileSize_returnsExpectedSize() throws IOException {
        String fileId = "file123";
        long expectedSize = 12345L;
        when(videoStorageService.getFileSizeFromDisk(fileId)).thenReturn(expectedSize);

        long size = streamVideoService.getFileSize(fileId);

        assertEquals(expectedSize, size);
        verify(videoStorageService).getFileSizeFromDisk(fileId);
    }

    @Test
    void getFileSize_propagatesIOException() throws IOException {
        String fileId = "badFile";
        when(videoStorageService.getFileSizeFromDisk(fileId)).thenThrow(new IOException("disk error"));

        assertThrows(IOException.class, () -> streamVideoService.getFileSize(fileId));
    }

    // -----------------------------------------------------------------------
    // getVideosToStream
    // -----------------------------------------------------------------------

    @Test
    void getVideosToStream_ordersByPriorityThenCreatedAtDesc() {
        VideoSource high = VideoSource.builder().id(1L).sourceId("hi").title("High Priority").priority(100).build();
        VideoSource low = VideoSource.builder().id(2L).sourceId("lo").title("Low Priority").priority(0).build();
        when(videoSourceRepository.findAllByVisibilityAndStatusOrderByPriorityDescCreatedAtDesc(VideoVisibility.FEED, VideoStatus.PUBLISHED))
                .thenReturn(List.of(high, low));

        List<VideoDto> videos = streamVideoService.getVideosToStream();

        assertEquals(2, videos.size());
        assertEquals("hi", videos.get(0).getFileId());
        assertEquals("lo", videos.get(1).getFileId());
    }

    @Test
    void getVideosToStream_returnsMappedDtos() {
        VideoSource source = VideoSource.builder()
                .id(1L).sourceId("src1").title("My Title").desc("My Desc").viewCount(42L).build();
        when(videoSourceRepository.findAllByVisibilityAndStatusOrderByPriorityDescCreatedAtDesc(VideoVisibility.FEED, VideoStatus.PUBLISHED))
                .thenReturn(List.of(source));

        List<VideoDto> videos = streamVideoService.getVideosToStream();

        assertNotNull(videos);
        assertEquals(1, videos.size());
        VideoDto dto = videos.getFirst();
        assertEquals("src1", dto.getFileId());
        assertEquals("My Title", dto.getTitle());
        assertEquals("My Desc", dto.getDesc());
        assertEquals(42L, dto.getViewCount());
        assertEquals(1L, dto.getId());
    }

    @Test
    void getVideosToStream_returnsEmptyListWhenNoVideos() {
        when(videoSourceRepository.findAllByVisibilityAndStatusOrderByPriorityDescCreatedAtDesc(VideoVisibility.FEED, VideoStatus.PUBLISHED))
                .thenReturn(Collections.emptyList());

        List<VideoDto> videos = streamVideoService.getVideosToStream();

        assertNotNull(videos);
        assertTrue(videos.isEmpty());
    }

    // -----------------------------------------------------------------------
    // getVideoById
    // -----------------------------------------------------------------------

    @Test
    void getVideoById_returnsDto_whenFound() {
        VideoSource source = VideoSource.builder()
                .id(1L).sourceId("src1").title("title").desc("desc").build();
        when(videoSourceRepository.findById(1L)).thenReturn(Optional.of(source));

        VideoDto dto = streamVideoService.getVideoById(1L);

        assertNotNull(dto);
        assertEquals("src1", dto.getFileId());
        assertEquals(1L, dto.getId());
    }

    @Test
    void getVideoById_hiddenVideo_answersLikeNotFound() {
        VideoSource source = VideoSource.builder().id(1L).sourceId("src1").visibility(VideoVisibility.HIDDEN).build();
        when(videoSourceRepository.findById(1L)).thenReturn(Optional.of(source));

        assertThrows(IllegalArgumentException.class, () -> streamVideoService.getVideoById(1L));
    }

    @Test
    void findPublicVideo_hiddenOrMissing_isEmpty_publishedIsPresent() {
        when(videoSourceRepository.findById(1L)).thenReturn(Optional.of(
                VideoSource.builder().id(1L).sourceId("src1").visibility(VideoVisibility.HIDDEN).build()));
        when(videoSourceRepository.findById(2L)).thenReturn(Optional.empty());
        when(videoSourceRepository.findById(3L)).thenReturn(Optional.of(
                VideoSource.builder().id(3L).sourceId("src3").status(VideoStatus.PENDING).build()));
        when(videoSourceRepository.findById(4L)).thenReturn(Optional.of(
                VideoSource.builder().id(4L).sourceId("src4").title("t").build()));

        assertTrue(streamVideoService.findPublicVideo(1L).isEmpty());
        assertTrue(streamVideoService.findPublicVideo(2L).isEmpty());
        assertTrue(streamVideoService.findPublicVideo(3L).isEmpty());
        assertEquals("src4", streamVideoService.findPublicVideo(4L).orElseThrow().getFileId());
    }

    @Test
    void getVideoById_collectionOnlyVideo_isReturned() {
        VideoSource source = VideoSource.builder().id(1L).sourceId("src1").visibility(VideoVisibility.COLLECTION_ONLY).build();
        when(videoSourceRepository.findById(1L)).thenReturn(Optional.of(source));

        VideoDto dto = streamVideoService.getVideoById(1L);

        assertEquals("src1", dto.getFileId());
    }

    @Test
    void getVideoById_flaggedOrPendingVideo_answersLikeNotFound() {
        for (VideoStatus status : List.of(VideoStatus.FLAGGED, VideoStatus.PENDING)) {
            VideoSource source = VideoSource.builder().id(1L).sourceId("src1").status(status).build();
            when(videoSourceRepository.findById(1L)).thenReturn(Optional.of(source));

            assertThrows(IllegalArgumentException.class, () -> streamVideoService.getVideoById(1L), status.name());
        }
    }

    @Test
    void getVideoById_throwsIllegalArgumentException_whenNotFound() {
        when(videoSourceRepository.findById(999L)).thenReturn(Optional.empty());

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> streamVideoService.getVideoById(999L));
        assertTrue(ex.getMessage().contains("999"));
    }

    // -----------------------------------------------------------------------
    // getVideoBySourceId
    // -----------------------------------------------------------------------

    @Test
    void getVideoBySourceId_returnsDto_whenFound() {
        VideoSource source = VideoSource.builder()
                .id(1L).sourceId("src1").title("title").desc("desc").build();
        when(videoSourceRepository.findBySourceId("src1")).thenReturn(Optional.of(source));

        VideoDto dto = streamVideoService.getVideoBySourceId("src1");

        assertNotNull(dto);
        assertEquals(1L, dto.getId());
        assertEquals("src1", dto.getFileId());
    }

    @Test
    void getVideoBySourceId_throwsIllegalArgumentException_whenNotFound() {
        when(videoSourceRepository.findBySourceId("missing")).thenReturn(Optional.empty());

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> streamVideoService.getVideoBySourceId("missing"));
        assertTrue(ex.getMessage().contains("missing"));
    }

    // -----------------------------------------------------------------------
    // updateDesc
    // -----------------------------------------------------------------------

    @Test
    void updateDesc_poemsTurnedOff_touchesNothing() {
        streamVideoService.updateDesc();

        verifyNoInteractions(chatGptService);
        verify(videoSourceRepository, never()).findAllByDescIsNullOrDesc(any());
        verify(videoSourceRepository, never()).save(any());
    }

    // -----------------------------------------------------------------------
    // toDto – URL construction
    // -----------------------------------------------------------------------

    @Test
    void toDto_buildsCorrectUrlsFromSourceId() {
        VideoSource source = VideoSource.builder()
                .id(42L).sourceId("abc123").title("Test Video").desc("Some description").build();

        VideoDto dto = streamVideoService.toDto(source, false);

        String expectedUrl = "https://canh-labs.com/api/v1/funny-app/video-stream/stream/abc123";
        assertEquals(expectedUrl, dto.getUrlLink());
        assertEquals(expectedUrl, dto.getEmbedLink());
        assertEquals("funnyapp", dto.getUserShared());
    }

    @Test
    void toDto_mapsAllFieldsCorrectly() {
        VideoSource source = VideoSource.builder()
                .id(7L).sourceId("xyz").title("My Movie").desc("Great film").build();

        VideoDto dto = streamVideoService.toDto(source, false);

        assertEquals(7L, dto.getId());
        assertEquals("xyz", dto.getFileId());
        assertEquals("My Movie", dto.getTitle());
        assertEquals("Great film", dto.getDesc());
    }

    // -----------------------------------------------------------------------
    // hlsUrl and the once-per-request flag read
    // -----------------------------------------------------------------------

    private static VideoSource readyVideo(long id) {
        return VideoSource.builder().id(id).sourceId("f" + id).hlsStatus(com.canhlabs.funnyapp.enums.HlsStatus.READY).build();
    }

    @Test
    void getVideosToStream_flagOn_readsFlagOnceForTheWholeList() {
        when(hlsPlaybackService.hlsEnabled()).thenReturn(true);
        when(videoSourceRepository.findAllByVisibilityAndStatusOrderByPriorityDescCreatedAtDesc(VideoVisibility.FEED, VideoStatus.PUBLISHED))
                .thenReturn(List.of(readyVideo(1), readyVideo(2), readyVideo(3)));

        List<VideoDto> videos = streamVideoService.getVideosToStream();

        verify(hlsPlaybackService, times(1)).hlsEnabled();
        assertEquals(3, videos.size());
        videos.forEach(v -> assertNotNull(v.getHlsUrl()));
    }

    @Test
    void getVideosToStream_flagOff_everyHlsUrlIsNull() {
        when(hlsPlaybackService.hlsEnabled()).thenReturn(false);
        when(videoSourceRepository.findAllByVisibilityAndStatusOrderByPriorityDescCreatedAtDesc(VideoVisibility.FEED, VideoStatus.PUBLISHED))
                .thenReturn(List.of(readyVideo(1), readyVideo(2)));

        streamVideoService.getVideosToStream().forEach(v -> assertNull(v.getHlsUrl()));
    }

    @Test
    void getVideoBySourceId_flagOn_setsHlsUrl() {
        when(hlsPlaybackService.hlsEnabled()).thenReturn(true);
        when(videoSourceRepository.findBySourceId("f1")).thenReturn(Optional.of(readyVideo(1)));

        assertEquals("https://canh-labs.com/api/v1/funny-app/video-stream/hls/f1/playlist.m3u8",
                streamVideoService.getVideoBySourceId("f1").getHlsUrl());
    }

    @Test
    void getVideosToStream_twoCallsWithinTtl_queryOnce() {
        when(videoSourceRepository.findAllByVisibilityAndStatusOrderByPriorityDescCreatedAtDesc(VideoVisibility.FEED, VideoStatus.PUBLISHED))
                .thenReturn(List.of(VideoSource.builder().id(1L).sourceId("a").title("A").build()));

        streamVideoService.getVideosToStream();
        streamVideoService.getVideosToStream();

        verify(videoSourceRepository, times(1))
                .findAllByVisibilityAndStatusOrderByPriorityDescCreatedAtDesc(VideoVisibility.FEED, VideoStatus.PUBLISHED);
    }

    @Test
    void getVideosToStream_fillsActiveCategorySlug_nullForHiddenOrNone() {
        VideoSource funny = VideoSource.builder().id(1L).sourceId("a").title("A").categoryId(1L).build();
        VideoSource hidden = VideoSource.builder().id(2L).sourceId("b").title("B").categoryId(9L).build();
        VideoSource none = VideoSource.builder().id(3L).sourceId("c").title("C").build();
        when(videoSourceRepository.findAllByVisibilityAndStatusOrderByPriorityDescCreatedAtDesc(VideoVisibility.FEED, VideoStatus.PUBLISHED))
                .thenReturn(List.of(funny, hidden, none));
        when(videoCategoryService.activeSlugs()).thenReturn(java.util.Map.of(1L, "funny"));

        List<VideoDto> videos = streamVideoService.getVideosToStream();

        assertEquals("funny", videos.get(0).getCategory());
        org.junit.jupiter.api.Assertions.assertNull(videos.get(1).getCategory());
        org.junit.jupiter.api.Assertions.assertNull(videos.get(2).getCategory());
        org.mockito.Mockito.verify(videoCategoryService, org.mockito.Mockito.times(1)).activeSlugs();
    }

    @Test
    void findPublicVideo_fillsCategory_onlyLooksUpWhenCategorized() {
        VideoSource source = VideoSource.builder().id(1L).sourceId("a").title("A").categoryId(1L)
                .visibility(VideoVisibility.FEED).status(VideoStatus.PUBLISHED).build();
        VideoSource plain = VideoSource.builder().id(2L).sourceId("b").title("B")
                .visibility(VideoVisibility.FEED).status(VideoStatus.PUBLISHED).build();
        when(videoSourceRepository.findById(1L)).thenReturn(java.util.Optional.of(source));
        when(videoSourceRepository.findById(2L)).thenReturn(java.util.Optional.of(plain));
        when(videoCategoryService.activeSlugs()).thenReturn(java.util.Map.of(1L, "funny"));

        assertEquals("funny", streamVideoService.findPublicVideo(1L).orElseThrow().getCategory());
        org.junit.jupiter.api.Assertions.assertNull(streamVideoService.findPublicVideo(2L).orElseThrow().getCategory());
        org.mockito.Mockito.verify(videoCategoryService, org.mockito.Mockito.times(1)).activeSlugs();
    }
}
