package com.canhlabs.funnyapp.service.admin;

import com.canhlabs.funnyapp.service.ingest.HlsTranscodeWorker;
import com.canhlabs.funnyapp.streaming.HlsStorage;
import com.canhlabs.funnyapp.cache.DriveFileLocks;
import com.canhlabs.funnyapp.cache.FeedCache;
import com.canhlabs.funnyapp.cache.PlaylistCache;
import com.canhlabs.funnyapp.cache.ReactionSummaryCache;
import com.canhlabs.funnyapp.dto.admin.AdminHlsStatusDto;
import com.canhlabs.funnyapp.dto.admin.AdminStatsDto;
import com.canhlabs.funnyapp.dto.admin.AdminVideoDto;
import com.canhlabs.funnyapp.entity.VideoSource;
import com.canhlabs.funnyapp.enums.VideoStatus;
import com.canhlabs.funnyapp.enums.VideoVisibility;
import com.canhlabs.funnyapp.enums.CommentStatus;
import com.canhlabs.funnyapp.enums.HlsStatus;
import com.canhlabs.funnyapp.exception.CustomException;
import com.canhlabs.funnyapp.repo.UserRepo;
import com.canhlabs.funnyapp.repo.VideoCommentRepository;
import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import com.canhlabs.funnyapp.service.ingest.VideoStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import com.canhlabs.funnyapp.repo.VideoCategoryRepository;
import org.springframework.data.jpa.domain.Specification;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class AdminVideoServiceImplTest {

    @Mock VideoSourceRepository videoSourceRepository;
    @Mock UserRepo userRepo;
    @Mock VideoCommentRepository commentRepository;
    @Mock VideoStorageService videoStorageService;
    @Mock HlsStorage hlsStorage;
    @Mock HlsTranscodeWorker hlsWorker;
    @Mock FeedCache feedCache;
    @Mock PlaylistCache playlistCache;
    @Mock ReactionSummaryCache reactionSummaryCache;
    @Mock VideoCategoryRepository videoCategoryRepository;
    DriveFileLocks locks = new DriveFileLocks();

    @InjectMocks AdminVideoServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service.injectVideoStorageService(videoStorageService);
        service.injectVideoCategoryRepository(videoCategoryRepository);
        service.injectVideoSourceRepository(videoSourceRepository);
        service.injectUserRepo(userRepo);
        service.injectVideoCommentRepository(commentRepository);
        service.injectHlsStorage(hlsStorage);
        service.injectHlsWorker(hlsWorker);
        service.injectDriveFileLocks(locks);
        service.injectFeedCache(feedCache);
        service.injectPlaylistCache(playlistCache);
        service.injectReactionSummaryCache(reactionSummaryCache);
    }

    // ── getVideos ──────────────────────────────────────────────────────────────

    @Test
    void getVideos_statusNull_callsFindAll() {
        Pageable pageable = PageRequest.of(0, 20);
        when(videoSourceRepository.findAll(pageable)).thenReturn(Page.empty());

        service.getVideos(null, null, pageable);

        verify(videoSourceRepository).findAll(pageable);
        verify(videoSourceRepository, never()).findAllByStatus(any(), any());
    }

    @Test
    void getVideos_statusProvided_callsFindAllByStatus() {
        Pageable pageable = PageRequest.of(0, 20);
        when(videoSourceRepository.findAllByStatus(VideoStatus.FLAGGED, pageable)).thenReturn(Page.empty());

        service.getVideos(VideoStatus.FLAGGED, null, pageable);

        verify(videoSourceRepository).findAllByStatus(VideoStatus.FLAGGED, pageable);
        verify(videoSourceRepository, never()).findAll(any(Pageable.class));
    }

    @Test
    void getVideos_mapsSourceToDto() {
        VideoSource source = videoSource(1L, "My Video", "https://thumb.jpg", VideoStatus.PUBLISHED);
        source.setViewCount(42L);
        source.setFileSize(1234L);
        Pageable pageable = PageRequest.of(0, 20);
        when(videoSourceRepository.findAll(pageable)).thenReturn(new PageImpl<>(List.of(source)));

        Page<AdminVideoDto> result = service.getVideos(null, null, pageable);

        assertEquals(1, result.getContent().size());
        AdminVideoDto dto = result.getContent().get(0);
        assertEquals(1L, dto.getId());
        assertEquals("My Video", dto.getTitle());
        assertEquals("https://thumb.jpg", dto.getThumbnailPath());
        assertEquals(VideoStatus.PUBLISHED, dto.getStatus());
        assertEquals(42L, dto.getViewCount());
        assertEquals(1234L, dto.getFileSize());
        assertEquals(0, dto.getPriority());
    }

    // ── updateStatus ──────────────────────────────────────────────────────────

    @Test
    void updateStatus_videoFound_setsStatusAndSaves() {
        VideoSource source = videoSource(5L, "Title", null, VideoStatus.PENDING);
        when(videoSourceRepository.findById(5L)).thenReturn(Optional.of(source));

        service.updateStatus(5L, VideoStatus.PUBLISHED);
        verify(reactionSummaryCache).invalidateAll();

        assertEquals(VideoStatus.PUBLISHED, source.getStatus());
        verify(videoSourceRepository).save(source);
    }

    @Test
    void updateStatus_videoNotFound_throwsIllegalArgumentException() {
        when(videoSourceRepository.findById(99L)).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> service.updateStatus(99L, VideoStatus.FLAGGED));
        verify(videoSourceRepository, never()).save(any());
    }

    // ── updateHidden ──────────────────────────────────────────────────────────

    @Test
    void updateVisibility_hidden_setsAndSaves() {
        VideoSource source = videoSource(5L, "Title", null, VideoStatus.PUBLISHED);
        when(videoSourceRepository.findById(5L)).thenReturn(Optional.of(source));

        service.updateVisibility(5L, VideoVisibility.HIDDEN);

        assertEquals(VideoVisibility.HIDDEN, source.getVisibility());
        verify(videoSourceRepository).save(source);
        verify(reactionSummaryCache).invalidateAll();
    }

    @Test
    void updateVisibility_feed_resetsCollectionOnly() {
        VideoSource source = videoSource(5L, "Title", null, VideoStatus.PUBLISHED);
        source.setVisibility(VideoVisibility.COLLECTION_ONLY);
        when(videoSourceRepository.findById(5L)).thenReturn(Optional.of(source));

        service.updateVisibility(5L, VideoVisibility.FEED);

        assertEquals(VideoVisibility.FEED, source.getVisibility());
        verify(videoSourceRepository).save(source);
    }

    @Test
    void updateVisibility_collectionOnly_setsAndSaves() {
        VideoSource source = videoSource(5L, "Title", null, VideoStatus.PUBLISHED);
        when(videoSourceRepository.findById(5L)).thenReturn(Optional.of(source));

        service.updateVisibility(5L, VideoVisibility.COLLECTION_ONLY);

        assertEquals(VideoVisibility.COLLECTION_ONLY, source.getVisibility());
        verify(videoSourceRepository).save(source);
    }

    @Test
    void updateVisibility_sameValue_returnsFalseAndSkipsSave() {
        VideoSource source = videoSource(5L, "Title", null, VideoStatus.PUBLISHED);
        when(videoSourceRepository.findById(5L)).thenReturn(Optional.of(source));

        assertFalse(service.updateVisibility(5L, VideoVisibility.FEED));

        verify(videoSourceRepository, never()).save(any());
        verify(feedCache, never()).invalidate();
        verify(playlistCache, never()).invalidateAll();
    }

    @Test
    void updateVisibility_changed_returnsTrueAndInvalidatesFeedCache() {
        VideoSource source = videoSource(5L, "Title", null, VideoStatus.PUBLISHED);
        when(videoSourceRepository.findById(5L)).thenReturn(Optional.of(source));

        assertTrue(service.updateVisibility(5L, VideoVisibility.HIDDEN));

        verify(feedCache).invalidate();
    }

    @Test
    void updateStatus_sameStatus_returnsFalseAndSkipsSave() {
        VideoSource source = videoSource(5L, "Title", null, VideoStatus.PENDING);
        when(videoSourceRepository.findById(5L)).thenReturn(Optional.of(source));

        assertFalse(service.updateStatus(5L, VideoStatus.PENDING));

        verify(videoSourceRepository, never()).save(any());
        verify(feedCache, never()).invalidate();
        verify(playlistCache, never()).invalidateAll();
    }

    @Test
    void updateStatus_changed_returnsTrue() {
        VideoSource source = videoSource(5L, "Title", null, VideoStatus.PENDING);
        when(videoSourceRepository.findById(5L)).thenReturn(Optional.of(source));

        assertTrue(service.updateStatus(5L, VideoStatus.FLAGGED));
    }

    @Test
    void updateVisibility_videoNotFound_throwsIllegalArgumentException() {
        when(videoSourceRepository.findById(99L)).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> service.updateVisibility(99L, VideoVisibility.HIDDEN));
        verify(videoSourceRepository, never()).save(any());
    }

    // ── updatePriority ────────────────────────────────────────────────────────

    @Test
    void updatePriority_videoFound_setsPriorityAndSaves() {
        VideoSource source = videoSource(5L, "Title", null, VideoStatus.PENDING);
        when(videoSourceRepository.findById(5L)).thenReturn(Optional.of(source));

        service.updatePriority(5L, 50);

        assertEquals(50, source.getPriority());
        verify(videoSourceRepository).save(source);
    }

    @Test
    void updatePriority_videoNotFound_throwsIllegalArgumentException() {
        when(videoSourceRepository.findById(99L)).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> service.updatePriority(99L, 10));
        verify(videoSourceRepository, never()).save(any());
    }

    @Test
    void updatePriority_negativeValue_throwsAndSkipsLookup() {
        assertThrows(RuntimeException.class, () -> service.updatePriority(5L, -1));
        verify(videoSourceRepository, never()).findById(any());
    }

    @Test
    void updatePriority_aboveMax_throwsAndSkipsLookup() {
        assertThrows(RuntimeException.class, () -> service.updatePriority(5L, 10000));
        verify(videoSourceRepository, never()).findById(any());
    }

    // ── updateDetails ─────────────────────────────────────────────────────────

    @Test
    void updateDetails_valid_trimsPersistsAndInvalidatesFeed() {
        VideoSource source = videoSource(5L, "Old", null, VideoStatus.PENDING);
        when(videoSourceRepository.findById(5L)).thenReturn(Optional.of(source));

        service.updateDetails(5L, "  New title  ", "  New desc ");

        assertEquals("New title", source.getTitle());
        assertEquals("New desc", source.getDesc());
        verify(videoSourceRepository).save(source);
        verify(feedCache).invalidate();
    }

    @Test
    void updateDetails_blankDescription_storedAsNull() {
        VideoSource source = videoSource(5L, "Old", null, VideoStatus.PENDING);
        source.setDesc("something");
        when(videoSourceRepository.findById(5L)).thenReturn(Optional.of(source));

        service.updateDetails(5L, "Old", "   ");

        assertNull(source.getDesc());
        verify(videoSourceRepository).save(source);
    }

    @Test
    void updateDetails_unchanged_skipsSaveAndCache() {
        VideoSource source = videoSource(5L, "Same", null, VideoStatus.PENDING);
        source.setDesc("d");
        when(videoSourceRepository.findById(5L)).thenReturn(Optional.of(source));

        service.updateDetails(5L, " Same ", "d");

        verify(videoSourceRepository, never()).save(any());
        verify(feedCache, never()).invalidate();
        verify(playlistCache, never()).invalidateAll();
    }

    @Test
    void updateDetails_invalidInput_throwsAndSkipsLookup() {
        assertThrows(RuntimeException.class, () -> service.updateDetails(5L, null, "d"));
        assertThrows(RuntimeException.class, () -> service.updateDetails(5L, "   ", "d"));
        assertThrows(RuntimeException.class, () -> service.updateDetails(5L, "x".repeat(201), "d"));
        assertThrows(RuntimeException.class, () -> service.updateDetails(5L, "ok", "x".repeat(2001)));
        verify(videoSourceRepository, never()).findById(any());
    }

    @Test
    void updateDetails_boundaryLengths_accepted() {
        VideoSource source = videoSource(5L, "Old", null, VideoStatus.PENDING);
        when(videoSourceRepository.findById(5L)).thenReturn(Optional.of(source));

        service.updateDetails(5L, "x".repeat(200), "y".repeat(2000));

        verify(videoSourceRepository).save(source);
    }

    @Test
    void updateDetails_unknownId_throws() {
        when(videoSourceRepository.findById(99L)).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> service.updateDetails(99L, "t", "d"));
        verify(videoSourceRepository, never()).save(any());
    }

    @Test
    void getVideos_mapsDescription() {
        VideoSource source = videoSource(5L, "T", null, VideoStatus.PENDING);
        source.setDesc("the desc");
        Pageable pageable = PageRequest.of(0, 10);
        when(videoSourceRepository.findAll(pageable)).thenReturn(new PageImpl<>(List.of(source)));

        assertEquals("the desc", service.getVideos(null, null, pageable).getContent().get(0).getDescription());
    }

    // ── deleteVideo ───────────────────────────────────────────────────────────

    private VideoSource source(String type, String sourceId) {
        VideoSource s = new VideoSource();
        s.setSourceType(type);
        s.setSourceId(sourceId);
        return s;
    }

    @Test
    void deleteVideo_defaults_deletesRowOnly() {
        when(videoSourceRepository.findById(7L)).thenReturn(Optional.of(source("google_drive", "abc")));

        service.deleteVideo(7L, false, false);

        verify(videoSourceRepository).deleteById(7L);
        verify(reactionSummaryCache).invalidateAll();
        verifyNoInteractions(videoStorageService);
    }

    @Test
    void deleteVideo_localOnly_deletesLocalFile() {
        when(videoSourceRepository.findById(7L)).thenReturn(Optional.of(source("google_drive", "abc")));

        service.deleteVideo(7L, true, false);

        verify(videoStorageService).deleteIfEligible("abc");
        verify(videoStorageService, never()).deleteDriveFile(any());
        verify(videoSourceRepository).deleteById(7L);
    }

    @Test
    void deleteVideo_driveOnly_deletesDriveFile() {
        when(videoSourceRepository.findById(7L)).thenReturn(Optional.of(source("google_drive", "abc")));

        service.deleteVideo(7L, false, true);

        verify(videoStorageService).deleteDriveFile("abc");
        verify(videoStorageService, never()).deleteIfEligible(any());
        verify(videoSourceRepository).deleteById(7L);
    }

    @Test
    void deleteVideo_nonDriveRow_skipsDrive() {
        when(videoSourceRepository.findById(7L)).thenReturn(Optional.of(source("youtube", "yt1")));

        service.deleteVideo(7L, false, true);

        verify(videoStorageService, never()).deleteDriveFile(any());
        verify(videoSourceRepository).deleteById(7L);
    }

    @Test
    void deleteVideo_driveFailure_keepsRow() {
        when(videoSourceRepository.findById(7L)).thenReturn(Optional.of(source("google_drive", "abc")));
        doThrow(new IllegalStateException("403")).when(videoStorageService).deleteDriveFile("abc");

        assertThrows(IllegalStateException.class, () -> service.deleteVideo(7L, true, true));

        verify(videoStorageService, never()).deleteIfEligible(any());
        verify(videoSourceRepository, never()).deleteById(any());
    }

    @Test
    void deleteVideo_unknownId_throws() {
        when(videoSourceRepository.findById(7L)).thenReturn(Optional.empty());

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.deleteVideo(7L, true, true));

        assertEquals("Video not found: 7", ex.getMessage());
        verify(videoSourceRepository, never()).deleteById(any());
    }

    @Test
    void deleteVideo_alwaysDeletesHlsDirectory_evenWithoutLocalFileFlag() {
        when(videoSourceRepository.findById(7L)).thenReturn(Optional.of(source("google_drive", "abc")));

        service.deleteVideo(7L, false, false);

        verify(hlsStorage).delete("abc");
        verify(videoStorageService, never()).deleteIfEligible(any());
        assertFalse(locks.isHeld("abc"));
    }

    @Test
    void deleteVideo_fileLocked_skipsHlsDeleteButRemovesRow() {
        when(videoSourceRepository.findById(7L)).thenReturn(Optional.of(source("google_drive", "abc")));
        locks.tryClaim("abc");

        service.deleteVideo(7L, false, false);

        verify(hlsStorage, never()).delete(any());
        verify(videoSourceRepository).deleteById(7L);
        assertTrue(locks.isHeld("abc")); // the other holder's claim is untouched
    }

    // ── HLS toggles ───────────────────────────────────────────────────────────

    private VideoSource hlsSource(String type, HlsStatus status) {
        VideoSource s = source(type, "abc");
        s.setId(42L);
        s.setHlsStatus(status);
        return s;
    }

    @Test
    void enableHls_noneOrError_becomesPendingClearsErrorAndWakesWorker() {
        for (HlsStatus from : List.of(HlsStatus.NONE, HlsStatus.ERROR)) {
            VideoSource s = hlsSource("google_drive", from);
            s.setHlsError("TIMEOUT");
            when(videoSourceRepository.findById(42L)).thenReturn(Optional.of(s));

            AdminHlsStatusDto dto = service.enableHls(42L);

            assertEquals(HlsStatus.PENDING, dto.getHlsStatus());
            assertNull(dto.getHlsError());
            assertEquals(42L, dto.getId());
            verify(videoSourceRepository).save(s);
            verify(hlsWorker).wakeUp();
            clearInvocations(videoSourceRepository, hlsWorker);
        }
    }

    @Test
    void enableHls_pendingProcessingReady_unchanged() {
        for (HlsStatus from : List.of(HlsStatus.PENDING, HlsStatus.PROCESSING, HlsStatus.READY)) {
            when(videoSourceRepository.findById(42L)).thenReturn(Optional.of(hlsSource("google_drive", from)));

            AdminHlsStatusDto dto = service.enableHls(42L);

            assertEquals(from, dto.getHlsStatus());
        }
        verify(videoSourceRepository, never()).save(any());
        verify(hlsWorker, never()).wakeUp();
    }

    @Test
    void enableHls_nonDrive_throws400() {
        when(videoSourceRepository.findById(42L)).thenReturn(Optional.of(hlsSource("youtube", HlsStatus.NONE)));

        CustomException ex = assertThrows(CustomException.class, () -> service.enableHls(42L));

        assertEquals(400, ex.getStatus().value());
        assertEquals("error.hls.notDriveVideo", ex.getMessageKey());
        verify(videoSourceRepository, never()).save(any());
    }

    @Test
    void enableHls_unknownId_throws404() {
        when(videoSourceRepository.findById(42L)).thenReturn(Optional.empty());

        CustomException ex = assertThrows(CustomException.class, () -> service.enableHls(42L));

        assertEquals(404, ex.getStatus().value());
        assertEquals("error.video.notFound", ex.getMessageKey());
    }

    @Test
    void disableHls_anyStatus_becomesNoneAndDeletesDirectory() {
        VideoSource s = hlsSource("google_drive", HlsStatus.READY);
        s.setHlsError("x");
        when(videoSourceRepository.findById(42L)).thenReturn(Optional.of(s));

        AdminHlsStatusDto dto = service.disableHls(42L);

        assertEquals(HlsStatus.NONE, dto.getHlsStatus());
        assertNull(dto.getHlsError());
        verify(videoSourceRepository).save(s);
        verify(hlsStorage).delete("abc");
        assertFalse(locks.isHeld("abc"));
    }

    @Test
    void disableHls_whileProcessing_neverConflicts_leavesCleanupToHolder() {
        VideoSource s = hlsSource("google_drive", HlsStatus.PROCESSING);
        when(videoSourceRepository.findById(42L)).thenReturn(Optional.of(s));
        locks.tryClaim("abc");

        AdminHlsStatusDto dto = service.disableHls(42L);

        assertEquals(HlsStatus.NONE, dto.getHlsStatus());
        verify(hlsStorage, never()).delete(any());
        assertTrue(locks.isHeld("abc"));
    }

    @Test
    void disableHls_deleteFails_releasesLock() {
        when(videoSourceRepository.findById(42L)).thenReturn(Optional.of(hlsSource("google_drive", HlsStatus.READY)));
        doThrow(new IllegalStateException("io")).when(hlsStorage).delete("abc");

        assertThrows(IllegalStateException.class, () -> service.disableHls(42L));

        assertFalse(locks.isHeld("abc"));
    }

    @Test
    void disableHls_nonDrive_throws400AndUnknown404() {
        when(videoSourceRepository.findById(42L)).thenReturn(Optional.of(hlsSource("youtube", HlsStatus.NONE)));
        assertEquals(400, assertThrows(CustomException.class, () -> service.disableHls(42L)).getStatus().value());

        when(videoSourceRepository.findById(42L)).thenReturn(Optional.empty());
        assertEquals(404, assertThrows(CustomException.class, () -> service.disableHls(42L)).getStatus().value());
    }

    @Test
    void getVideos_hlsStatusNullForNonDrive_andShownForDrive() {
        VideoSource drive = hlsSource("google_drive", HlsStatus.ERROR);
        drive.setHlsError("TIMEOUT");
        VideoSource yt = hlsSource("youtube", HlsStatus.NONE);
        Pageable pageable = PageRequest.of(0, 20);
        when(videoSourceRepository.findAll(pageable)).thenReturn(new PageImpl<>(List.of(drive, yt)));

        List<AdminVideoDto> out = service.getVideos(null, null, pageable).getContent();

        assertEquals(HlsStatus.ERROR, out.get(0).getHlsStatus());
        assertEquals("TIMEOUT", out.get(0).getHlsError());
        assertNull(out.get(1).getHlsStatus());
        assertNull(out.get(1).getHlsError());
    }

    // ── getVideos search ──────────────────────────────────────────────────────

    private static final class SpecProbe {
        final jakarta.persistence.criteria.CriteriaBuilder cb = org.mockito.Mockito.mock(jakarta.persistence.criteria.CriteriaBuilder.class);
        final jakarta.persistence.criteria.Path<Object> title = pathMock();
        final jakarta.persistence.criteria.Path<Object> sourceId = pathMock();
        final jakarta.persistence.criteria.Path<Object> id = pathMock();
        final jakarta.persistence.criteria.Path<Object> status = pathMock();
        final jakarta.persistence.criteria.Expression<String> lowTitle = exprMock();
        final jakarta.persistence.criteria.Expression<String> lowSource = exprMock();
        final jakarta.persistence.criteria.Predicate predicate = org.mockito.Mockito.mock(jakarta.persistence.criteria.Predicate.class);

        @SuppressWarnings("unchecked")
        private static jakarta.persistence.criteria.Path<Object> pathMock() {
            return org.mockito.Mockito.mock(jakarta.persistence.criteria.Path.class);
        }

        @SuppressWarnings("unchecked")
        private static jakarta.persistence.criteria.Expression<String> exprMock() {
            return org.mockito.Mockito.mock(jakarta.persistence.criteria.Expression.class);
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        void apply(Specification<VideoSource> spec) {
            jakarta.persistence.criteria.Root root = org.mockito.Mockito.mock(jakarta.persistence.criteria.Root.class);
            org.mockito.Mockito.lenient().when(root.get("title")).thenReturn(title);
            org.mockito.Mockito.lenient().when(root.get("sourceId")).thenReturn(sourceId);
            org.mockito.Mockito.lenient().when(root.get("id")).thenReturn(id);
            org.mockito.Mockito.lenient().when(root.get("status")).thenReturn(status);
            org.mockito.Mockito.lenient().when(cb.lower((jakarta.persistence.criteria.Expression) title)).thenReturn(lowTitle);
            org.mockito.Mockito.lenient().when(cb.lower((jakarta.persistence.criteria.Expression) sourceId)).thenReturn(lowSource);
            org.mockito.Mockito.lenient().when(cb.like(org.mockito.ArgumentMatchers.<jakarta.persistence.criteria.Expression<String>>any(),
                    org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.eq('\\'))).thenReturn(predicate);
            org.mockito.Mockito.lenient().when(cb.equal(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(Object.class))).thenReturn(predicate);
            org.mockito.Mockito.lenient().when(cb.or(org.mockito.ArgumentMatchers.<jakarta.persistence.criteria.Predicate[]>any())).thenReturn(predicate);
            org.mockito.Mockito.lenient().when(cb.and(org.mockito.ArgumentMatchers.<jakarta.persistence.criteria.Predicate[]>any())).thenReturn(predicate);
            spec.toPredicate(root, org.mockito.Mockito.mock(jakarta.persistence.criteria.CriteriaQuery.class), cb);
        }
    }

    @SuppressWarnings("unchecked")
    private SpecProbe runSearch(VideoStatus status, String q) {
        Pageable pageable = PageRequest.of(0, 20);
        when(videoSourceRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(Page.empty());
        service.getVideos(status, q, pageable);
        org.mockito.ArgumentCaptor<Specification<VideoSource>> cap =
                org.mockito.ArgumentCaptor.forClass(Specification.class);
        verify(videoSourceRepository).findAll(cap.capture(), eq(pageable));
        SpecProbe probe = new SpecProbe();
        probe.apply(cap.getValue());
        return probe;
    }

    @Test
    void getVideos_blankQ_keepsOldBehaviour() {
        Pageable pageable = PageRequest.of(0, 20);
        when(videoSourceRepository.findAllByStatus(VideoStatus.FLAGGED, pageable)).thenReturn(Page.empty());
        when(videoSourceRepository.findAll(pageable)).thenReturn(Page.empty());

        service.getVideos(VideoStatus.FLAGGED, "   ", pageable);
        service.getVideos(null, "", pageable);

        verify(videoSourceRepository).findAllByStatus(VideoStatus.FLAGGED, pageable);
        verify(videoSourceRepository).findAll(pageable);
        verify(videoSourceRepository, never()).findAll(any(Specification.class), any(Pageable.class));
    }

    @Test
    void getVideos_titleMatchIsCaseInsensitiveContains() {
        SpecProbe p = runSearch(null, "  Funny CAT ");

        verify(p.cb).like(p.lowTitle, "%funny cat%", '\\');
        verify(p.cb, never()).equal(any(), any(Object.class));
    }

    @Test
    void getVideos_matchesSourceId() {
        SpecProbe p = runSearch(null, "dQw4w9WgXcQ");

        verify(p.cb).like(p.lowSource, "%dqw4w9wgxcq%", '\\');
    }

    @Test
    void getVideos_numericQ_alsoMatchesId() {
        SpecProbe p = runSearch(null, " 42 ");

        verify(p.cb).equal(p.id, 42L);
    }

    @Test
    void getVideos_overlongDigits_doesNotMatchId() {
        SpecProbe p = runSearch(null, "9".repeat(30));

        verify(p.cb, never()).equal(any(), any(Object.class));
    }

    @Test
    void getVideos_wildcardsAreLiteral() {
        SpecProbe p = runSearch(null, "50%_Off");

        verify(p.cb).like(p.lowTitle, "%50\\%\\_off%", '\\');
    }

    @Test
    void getVideos_qCombinedWithStatus() {
        SpecProbe p = runSearch(VideoStatus.FLAGGED, "cat");

        verify(p.cb).equal(p.status, VideoStatus.FLAGGED);
        verify(p.cb).like(p.lowTitle, "%cat%", '\\');
    }

    @Test
    void getVideos_longQ_isTruncatedTo100() {
        SpecProbe p = runSearch(null, "a".repeat(150));

        verify(p.cb).like(p.lowTitle, "%" + "a".repeat(100) + "%", '\\');
    }

    // ── getStats ──────────────────────────────────────────────────────────────

    @Test
    void getStats_returnsAggregatedCounts() {
        when(videoSourceRepository.count()).thenReturn(100L);
        when(videoSourceRepository.countByStatus(VideoStatus.PENDING)).thenReturn(12L);
        when(videoSourceRepository.countByStatus(VideoStatus.FLAGGED)).thenReturn(5L);
        when(userRepo.count()).thenReturn(42L);
        when(commentRepository.count()).thenReturn(300L);
        when(commentRepository.countByStatus(CommentStatus.REMOVED)).thenReturn(7L);
        when(videoSourceRepository.sumFileSize()).thenReturn(5_368_709_120L);

        AdminStatsDto stats = service.getStats();

        assertEquals(100L, stats.getTotalVideos());
        assertEquals(42L,  stats.getTotalUsers());
        assertEquals(12L,  stats.getPendingCount());
        assertEquals(5L,   stats.getFlaggedCount());
        assertEquals(300L, stats.getTotalComments());
        assertEquals(7L,   stats.getRemovedComments());
        assertEquals(5_368_709_120L, stats.getTotalFileSize());
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private static VideoSource videoSource(Long id, String title, String thumbnail, VideoStatus status) {
        VideoSource v = new VideoSource();
        v.setId(id);
        v.setTitle(title);
        v.setThumbnailPath(thumbnail);
        v.setStatus(status);
        return v;
    }

    // ── feed cache eviction ───────────────────────────────────────────────────

    @Test
    void feedMutations_invalidateTheFeedCache() {
        VideoSource s = hlsSource("google_drive", HlsStatus.NONE);
        when(videoSourceRepository.findById(42L)).thenReturn(Optional.of(s));

        service.updateStatus(42L, VideoStatus.FLAGGED);
        service.updatePriority(42L, 5);
        service.updateVisibility(42L, VideoVisibility.HIDDEN);
        service.deleteVideo(42L, false, false);
        service.enableHls(42L);
        service.disableHls(42L);

        verify(feedCache, times(6)).invalidate();
        verify(playlistCache, times(4)).invalidateAll();
    }

    @Test
    void failedMutation_doesNotInvalidateTheFeedCache() {
        when(videoSourceRepository.findById(99L)).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> service.updateVisibility(99L, VideoVisibility.HIDDEN));

        verify(feedCache, never()).invalidate();
        verify(playlistCache, never()).invalidateAll();
    }

    // ── category (ADR-0048) ───────────────────────────────────────────────────

    @Test
    void updateCategory_setsAndInvalidatesFeed() {
        VideoSource source = videoSource(5L, "Title", null, VideoStatus.PUBLISHED);
        when(videoSourceRepository.findById(5L)).thenReturn(Optional.of(source));
        when(videoCategoryRepository.existsById(3L)).thenReturn(true);

        assertTrue(service.updateCategory(5L, 3L));

        assertEquals(3L, source.getCategoryId());
        verify(videoSourceRepository).save(source);
        verify(feedCache).invalidate();
    }

    @Test
    void updateCategory_null_clearsWithoutLookup() {
        VideoSource source = videoSource(5L, "Title", null, VideoStatus.PUBLISHED);
        source.setCategoryId(3L);
        when(videoSourceRepository.findById(5L)).thenReturn(Optional.of(source));

        assertTrue(service.updateCategory(5L, null));

        assertNull(source.getCategoryId());
        verify(videoCategoryRepository, never()).existsById(any());
        verify(videoSourceRepository).save(source);
    }

    @Test
    void updateCategory_unchanged_savesNothing() {
        VideoSource source = videoSource(5L, "Title", null, VideoStatus.PUBLISHED);
        source.setCategoryId(3L);
        when(videoSourceRepository.findById(5L)).thenReturn(Optional.of(source));
        when(videoCategoryRepository.existsById(3L)).thenReturn(true);

        assertFalse(service.updateCategory(5L, 3L));

        verify(videoSourceRepository, never()).save(any());
        verify(feedCache, never()).invalidate();
    }

    @Test
    void updateCategory_unknownCategory_rejectedBeforeLoadingVideo() {
        when(videoCategoryRepository.existsById(77L)).thenReturn(false);

        assertThrows(CustomException.class, () -> service.updateCategory(5L, 77L));

        verify(videoSourceRepository, never()).findById(any());
    }

    @Test
    void updateCategory_unknownVideo_throws() {
        when(videoCategoryRepository.existsById(3L)).thenReturn(true);
        when(videoSourceRepository.findById(99L)).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> service.updateCategory(99L, 3L));
    }

    @Test
    @SuppressWarnings("unchecked")
    void getVideos_categoryFilter_usesSpecification() {
        VideoSource source = videoSource(5L, "Title", null, VideoStatus.PUBLISHED);
        source.setCategoryId(3L);
        when(videoSourceRepository.findAll(any(Specification.class),
                any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(source)));

        var page = service.getVideos(null, null, "3", PageRequest.of(0, 20));
        var none = service.getVideos(VideoStatus.PUBLISHED, "tit", "none", PageRequest.of(0, 20));

        assertEquals(3L, page.getContent().get(0).getCategoryId());
        assertEquals(1, none.getTotalElements());
        verify(videoSourceRepository, times(2)).findAll(any(Specification.class),
                any(Pageable.class));
    }

    @Test
    void getVideos_badCategoryFilter_rejected() {
        var pageable = PageRequest.of(0, 20);
        assertThrows(CustomException.class, () -> service.getVideos(null, null, "abc", pageable));
    }

    // ── story ────────────────────────────────────────────────────────────────

    @Test
    void updateDetails_story_stripsKeepsLineBreaksAndInvalidatesFeed() {
        VideoSource source = videoSource(5L, "Title", null, VideoStatus.PUBLISHED);
        when(videoSourceRepository.findById(5L)).thenReturn(Optional.of(source));

        service.updateDetails(5L, "Title", null, "  Dòng 1\n\nDòng 2  ");

        assertEquals("Dòng 1\n\nDòng 2", source.getStory());
        verify(videoSourceRepository).save(source);
        verify(feedCache).invalidate();
    }

    @Test
    void updateDetails_storyNull_keepsExisting_blankClears() {
        VideoSource source = videoSource(5L, "Title", null, VideoStatus.PUBLISHED);
        source.setStory("Old story");
        when(videoSourceRepository.findById(5L)).thenReturn(Optional.of(source));

        service.updateDetails(5L, "Title", null, null);
        assertEquals("Old story", source.getStory());
        verify(videoSourceRepository, never()).save(any());

        service.updateDetails(5L, "Title", null, "   ");
        assertNull(source.getStory());
        verify(videoSourceRepository).save(source);
    }

    @Test
    void updateDetails_storyTooLong_rejectedBeforeLookup() {
        String max = "x".repeat(AdminVideoServiceImpl.MAX_STORY);
        VideoSource source = videoSource(5L, "Title", null, VideoStatus.PUBLISHED);
        when(videoSourceRepository.findById(5L)).thenReturn(Optional.of(source));

        service.updateDetails(5L, "Title", null, max);
        assertEquals(max, source.getStory());
        assertThrows(CustomException.class, () -> service.updateDetails(6L, "Title", null, max + "x"));
        verify(videoSourceRepository, never()).findById(6L);
    }

    @Test
    void getVideos_dtoCarriesStory() {
        VideoSource source = videoSource(5L, "Title", null, VideoStatus.PUBLISHED);
        source.setStory("S");
        when(videoSourceRepository.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(source)));

        assertEquals("S", service.getVideos(null, null, PageRequest.of(0, 20)).getContent().get(0).getStory());
    }
}
