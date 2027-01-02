package com.canhlabs.funnyapp.service.suggestion;

import com.canhlabs.funnyapp.client.VideoImportProperties;
import com.canhlabs.funnyapp.service.ingest.ImportUrlResolver;
import com.canhlabs.funnyapp.service.ingest.VideoImportServiceImpl;
import com.canhlabs.funnyapp.service.ingest.VideoImportWorker;
import com.canhlabs.funnyapp.cache.TestCaches;
import com.canhlabs.funnyapp.utils.RedirectProbe;
import com.canhlabs.funnyapp.dto.admin.CreateVideoImportResultDto;
import com.canhlabs.funnyapp.dto.suggestion.SuggestionDto;
import com.canhlabs.funnyapp.entity.User;
import com.canhlabs.funnyapp.entity.VideoSuggestion;
import com.canhlabs.funnyapp.enums.ImportPlatform;
import com.canhlabs.funnyapp.enums.VideoVisibility;
import com.canhlabs.funnyapp.enums.ImportStatus;
import com.canhlabs.funnyapp.enums.SuggestionFilter;
import com.canhlabs.funnyapp.enums.SuggestionRejectReason;
import com.canhlabs.funnyapp.enums.SuggestionStatus;
import com.canhlabs.funnyapp.enums.SuggestionTransition;
import com.canhlabs.funnyapp.event.SuggestionReviewedEvent;
import com.canhlabs.funnyapp.exception.CustomException;
import com.canhlabs.funnyapp.repo.SuggestionLiveRef;
import com.canhlabs.funnyapp.repo.UserRepo;
import com.canhlabs.funnyapp.repo.VideoImportJobRepository;
import com.canhlabs.funnyapp.repo.VideoSuggestionRepository;
import com.canhlabs.funnyapp.service.ingest.VideoImportService;
import com.canhlabs.funnyapp.utils.ImportUrlValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class VideoSuggestionServiceImplTest {

    private static final String YT = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
    private static final long USER = 7L;
    private static final long ADMIN = 99L;

    @Mock VideoSuggestionRepository repository;
    @Mock VideoImportJobRepository jobRepository;
    @Mock VideoImportService importService;
    @Mock VideoImportWorker importWorker;
    @Mock UserRepo userRepo;
    @Mock ApplicationEventPublisher eventPublisher;
    @Mock PlatformTransactionManager transactionManager;

    private VideoImportProperties videoImportProps;
    private VideoSuggestionProperties videoSuggestionProps;
    private VideoSuggestionServiceImpl service;

    @BeforeEach
    void setUp() {
        videoImportProps = new VideoImportProperties();
        videoSuggestionProps = new VideoSuggestionProperties();
        videoImportProps.setEnabled(true);
        service = new VideoSuggestionServiceImpl(repository, jobRepository, importService, importWorker,
                new ImportUrlResolver(new ImportUrlValidator(), url -> Optional.empty(), TestCaches.factory()), userRepo, videoImportProps, videoSuggestionProps, eventPublisher, transactionManager);
        when(repository.saveAndFlush(any(VideoSuggestion.class))).thenAnswer(inv -> {
            VideoSuggestion s = inv.getArgument(0);
            s.setId(55L);
            return s;
        });
        when(repository.save(any(VideoSuggestion.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private VideoSuggestionServiceImpl serviceWithProbe(RedirectProbe probe) {
        return new VideoSuggestionServiceImpl(repository, jobRepository, importService, importWorker,
                new ImportUrlResolver(new ImportUrlValidator(), probe, TestCaches.factory()), userRepo, videoImportProps, videoSuggestionProps, eventPublisher, transactionManager);
    }

    private static VideoSuggestion pending(long id) {
        return VideoSuggestion.builder().id(id).userId(USER).sourceUrl(YT).normalizedUrl(YT)
                .platform(ImportPlatform.YOUTUBE).title("Funny cat").build();
    }

    private static void assertError(Runnable call, HttpStatus status, String key) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(CustomException.class, e -> {
            assertThat(e.getStatus()).isEqualTo(status);
            assertThat(e.getMessageKey()).isEqualTo(key);
        });
    }

    private static User user(long id, String email) {
        User u = new User();
        u.setId(id);
        u.setUserName(email);
        return u;
    }

    private void importCreates(long jobId) {
        when(importService.createResolved(any(), any(), eq(ADMIN), eq(VideoVisibility.FEED)))
                .thenReturn(CreateVideoImportResultDto.LineResult.builder().line(1).jobId(jobId).build());
    }

    // ── submit ──────────────────────────────────────────────────────────────────

    @Test
    void submit_validUrl_savesPendingNormalized_withoutAdminFields() {
        SuggestionDto dto = service.submit(USER, "  https://youtu.be/dQw4w9WgXcQ ", "  Funny   cat ", " why fun ");

        ArgumentCaptor<VideoSuggestion> captor = ArgumentCaptor.forClass(VideoSuggestion.class);
        verify(repository).saveAndFlush(captor.capture());
        VideoSuggestion saved = captor.getValue();
        assertThat(saved.getUserId()).isEqualTo(USER);
        assertThat(saved.getNormalizedUrl()).isEqualTo(YT);
        assertThat(saved.getPlatform()).isEqualTo(ImportPlatform.YOUTUBE);
        assertThat(saved.getTitle()).isEqualTo("Funny cat");
        assertThat(saved.getNote()).isEqualTo("why fun");
        assertThat(saved.getStatus()).isEqualTo(SuggestionStatus.PENDING);
        assertThat(dto.getId()).isEqualTo(55L);
        assertThat(dto.getStatus()).isEqualTo(SuggestionStatus.PENDING);
        assertThat(dto.isLive()).isFalse();
        assertThat(dto.getLiveVideoId()).isNull();
        assertThat(dto.getSuggesterName()).isNull();
        assertThat(dto.getImportJobId()).isNull();
    }

    @Test
    void submit_blankTitleAndNote_storedAsNull() {
        service.submit(USER, YT, "   ", "  ");

        ArgumentCaptor<VideoSuggestion> captor = ArgumentCaptor.forClass(VideoSuggestion.class);
        verify(repository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getTitle()).isNull();
        assertThat(captor.getValue().getNote()).isNull();
    }

    @Test
    void submit_nullTitleAndNote_storedAsNull() {
        service.submit(USER, YT, null, null);

        ArgumentCaptor<VideoSuggestion> captor = ArgumentCaptor.forClass(VideoSuggestion.class);
        verify(repository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getTitle()).isNull();
        assertThat(captor.getValue().getNote()).isNull();
    }

    @Test
    void submit_invalidUrl_400() {
        assertError(() -> service.submit(USER, "http://www.youtube.com/watch?v=dQw4w9WgXcQ", null, null),
                HttpStatus.BAD_REQUEST, "error.suggestion.invalidUrl");
        assertError(() -> service.submit(USER, "https://evil.example.com/x", null, null),
                HttpStatus.BAD_REQUEST, "error.suggestion.invalidUrl");
        assertError(() -> service.submit(USER, null, null, null),
                HttpStatus.BAD_REQUEST, "error.suggestion.invalidUrl");
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void submit_duplicatePending_409() {
        when(repository.existsByNormalizedUrlAndStatus(YT, SuggestionStatus.PENDING)).thenReturn(true);

        assertError(() -> service.submit(USER, YT, null, null), HttpStatus.CONFLICT, "error.suggestion.duplicate");
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void submit_activeOrDoneImportForUrl_409() {
        when(jobRepository.existsByNormalizedUrlAndStatusIn(eq(YT), anyCollection())).thenReturn(true);

        assertError(() -> service.submit(USER, YT, null, null), HttpStatus.CONFLICT, "error.suggestion.duplicate");

        ArgumentCaptor<java.util.Collection<ImportStatus>> statuses = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(jobRepository).existsByNormalizedUrlAndStatusIn(eq(YT), statuses.capture());
        assertThat(statuses.getValue()).containsExactlyInAnyOrder(
                ImportStatus.PENDING, ImportStatus.DOWNLOADING, ImportStatus.UPLOADING, ImportStatus.DONE);
    }

    @Test
    void submit_lostRaceOnUniqueIndex_409() {
        when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("uq"));

        assertError(() -> service.submit(USER, YT, null, null), HttpStatus.CONFLICT, "error.suggestion.duplicate");
    }

    @Test
    void submit_sixthInTwentyFourHours_429() {
        when(repository.countByUserIdAndCreatedAtAfter(eq(USER), any(Instant.class))).thenReturn(5L);

        assertThatThrownBy(() -> service.submit(USER, YT, null, null)).isInstanceOfSatisfying(CustomException.class, e -> {
            assertThat(e.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
            assertThat(e.getMessageKey()).isEqualTo("error.suggestion.dailyLimit");
            assertThat(e.getArgs()).containsExactly(5);
        });
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void submit_fifthInTwentyFourHours_allowed_andWindowIsRolling24h() {
        when(repository.countByUserIdAndCreatedAtAfter(eq(USER), any(Instant.class))).thenReturn(4L);
        Instant before = Instant.now();

        service.submit(USER, YT, null, null);

        ArgumentCaptor<Instant> since = ArgumentCaptor.forClass(Instant.class);
        verify(repository).countByUserIdAndCreatedAtAfter(eq(USER), since.capture());
        assertThat(since.getValue()).isBetween(before.minusSeconds(24 * 3600 + 5), Instant.now().minusSeconds(24 * 3600 - 5));
    }

    @Test
    void submit_limitIsConfigurable() {
        videoSuggestionProps.setDailyLimit(2);
        when(repository.countByUserIdAndCreatedAtAfter(eq(USER), any(Instant.class))).thenReturn(2L);

        assertError(() -> service.submit(USER, YT, null, null), HttpStatus.TOO_MANY_REQUESTS, "error.suggestion.dailyLimit");
    }

    // ── mine ────────────────────────────────────────────────────────────────────

    private static VideoSuggestion approved(long id, Long jobId) {
        VideoSuggestion s = pending(id);
        s.setStatus(SuggestionStatus.APPROVED);
        s.setImportJobId(jobId);
        return s;
    }

    @Test
    void mine_noFilter_newestFirst_andLiveVideoIdFromOneBatchQuery() {
        VideoSuggestion live = approved(1, 10L);
        VideoSuggestion notYet = approved(2, 11L);
        VideoSuggestion waiting = pending(3);
        when(repository.findByUserId(eq(USER), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(live, notYet, waiting)));
        when(repository.findLiveRefs(anyCollection())).thenReturn(List.of(new SuggestionLiveRef(1L, 501L, "drive-501")));

        Page<SuggestionDto> page = service.mine(USER, null, 0, 20);

        assertThat(page.getContent()).extracting(SuggestionDto::getId).containsExactly(1L, 2L, 3L);
        assertThat(page.getContent().get(0).isLive()).isTrue();
        assertThat(page.getContent().get(0).getLiveVideoId()).isEqualTo(501L);
        assertThat(page.getContent().get(0).getLiveFileId()).isEqualTo("drive-501");
        assertThat(page.getContent().get(1).isLive()).isFalse();
        assertThat(page.getContent().get(1).getLiveVideoId()).isNull();
        assertThat(page.getContent().get(1).getLiveFileId()).isNull();
        assertThat(page.getContent().get(2).isLive()).isFalse();
        // user endpoints never expose admin fields
        assertThat(page.getContent().get(0).getImportJobId()).isNull();
        assertThat(page.getContent().get(0).getSuggesterName()).isNull();

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(repository).findByUserId(eq(USER), pageable.capture());
        assertThat(pageable.getValue().getSort().toString()).isEqualTo("createdAt: DESC,id: DESC");
        ArgumentCaptor<java.util.Collection<Long>> ids = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(repository, times(1)).findLiveRefs(ids.capture());
        assertThat(ids.getValue()).containsExactlyInAnyOrder(1L, 2L); // only approved suggestions with a job
    }

    @Test
    void mine_statusFilters_routeToTheRightQuery() {
        when(repository.findByUserIdAndStatus(eq(USER), any(), any(Pageable.class))).thenReturn(Page.empty());
        when(repository.findLiveByUserId(eq(USER), any(Pageable.class))).thenReturn(Page.empty());

        service.mine(USER, SuggestionFilter.REJECTED, 0, 20);
        verify(repository).findByUserIdAndStatus(eq(USER), eq(SuggestionStatus.REJECTED), any(Pageable.class));

        service.mine(USER, SuggestionFilter.PENDING, 0, 20);
        verify(repository).findByUserIdAndStatus(eq(USER), eq(SuggestionStatus.PENDING), any(Pageable.class));

        service.mine(USER, SuggestionFilter.APPROVED, 0, 20);
        verify(repository).findByUserIdAndStatus(eq(USER), eq(SuggestionStatus.APPROVED), any(Pageable.class));

        service.mine(USER, SuggestionFilter.LIVE, 0, 20);
        verify(repository).findLiveByUserId(eq(USER), any(Pageable.class));
        verify(repository, never()).findLiveRefs(anyCollection()); // empty pages need no lookup
    }

    @Test
    void mine_clampsSizeAndNegativePage() {
        when(repository.findByUserId(eq(USER), any(Pageable.class))).thenReturn(Page.empty());

        service.mine(USER, null, -3, 500);
        service.mine(USER, null, 2, 0);

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(repository, times(2)).findByUserId(eq(USER), pageable.capture());
        assertThat(pageable.getAllValues().get(0).getPageSize()).isEqualTo(50);
        assertThat(pageable.getAllValues().get(0).getPageNumber()).isZero();
        assertThat(pageable.getAllValues().get(1).getPageSize()).isEqualTo(1);
        assertThat(pageable.getAllValues().get(1).getPageNumber()).isEqualTo(2);
    }

    // ── admin list ──────────────────────────────────────────────────────────────

    @Test
    void list_noFilter_pendingFirstQuery_withSuggesterNameMaskedAndJobId() {
        VideoSuggestion live = approved(1, 10L);
        when(repository.findAllPendingFirst(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(pending(2), live)));
        when(repository.findLiveRefs(anyCollection())).thenReturn(List.of(new SuggestionLiveRef(1L, 501L, "drive-501")));
        when(userRepo.findAllById(any(Iterable.class))).thenReturn(List.of(user(USER, "bob@example.com")));

        Page<SuggestionDto> page = service.list(null, 0, 20);

        assertThat(page.getContent()).extracting(SuggestionDto::getId).containsExactly(2L, 1L);
        assertThat(page.getContent().get(0).getSuggesterName()).isEqualTo("bob");
        assertThat(page.getContent().get(1).getImportJobId()).isEqualTo(10L);
        assertThat(page.getContent().get(1).isLive()).isTrue();
        assertThat(page.getContent().get(1).getLiveVideoId()).isEqualTo(501L);
    }

    @Test
    void list_statusFilters() {
        when(repository.findAllByStatusNewest(any(), any(Pageable.class))).thenReturn(Page.empty());
        when(repository.findAllLiveNewest(any(Pageable.class))).thenReturn(Page.empty());

        service.list(SuggestionFilter.PENDING, 0, 20);
        verify(repository).findAllByStatusNewest(eq(SuggestionStatus.PENDING), any(Pageable.class));
        service.list(SuggestionFilter.LIVE, 1, 10);
        verify(repository).findAllLiveNewest(any(Pageable.class));
        verifyNoInteractions(userRepo);
    }

    @Test
    void pendingCount_countsPending() {
        when(repository.countByStatus(SuggestionStatus.PENDING)).thenReturn(4L);

        assertThat(service.pendingCount()).isEqualTo(4L);
    }

    @Test
    void submit_facebookShareLink_storesResolvedReel_andKeepsTheOriginalLink() {
        String share = "https://www.facebook.com/share/v/1HLVN1zZ6T/";
        List<String> probed = new ArrayList<>();
        VideoSuggestionServiceImpl withProbe = serviceWithProbe(u -> {
            probed.add(u);
            return Optional.of("https://www.facebook.com/reel/1987308575243562/?rdid=x");
        });

        withProbe.submit(USER, share, null, null);

        ArgumentCaptor<VideoSuggestion> captor = ArgumentCaptor.forClass(VideoSuggestion.class);
        verify(repository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getSourceUrl()).isEqualTo(share);
        assertThat(captor.getValue().getNormalizedUrl()).isEqualTo("https://www.facebook.com/reel/1987308575243562");
        assertThat(captor.getValue().getPlatform()).isEqualTo(ImportPlatform.FACEBOOK);
        assertThat(probed).containsExactly(share);
    }

    @Test
    void submit_overDailyLimit_rejectsBeforeProbingTheShareLink() {
        when(repository.countByUserIdAndCreatedAtAfter(eq(USER), any())).thenReturn(5L);
        List<String> probed = new ArrayList<>();
        VideoSuggestionServiceImpl withProbe = serviceWithProbe(u -> {
            probed.add(u);
            return Optional.empty();
        });

        assertError(() -> withProbe.submit(USER, "https://www.facebook.com/share/v/1HLVN1zZ6T/", null, null),
                HttpStatus.TOO_MANY_REQUESTS, "error.suggestion.dailyLimit");
        assertThat(probed).isEmpty();
    }

    @Test
    void approve_unexpandableFbWatch_importsTheStoredUrls_withoutAnyProbe() {
        VideoSuggestion s = pending(5);
        s.setSourceUrl("https://fb.watch/abcDEF_12/?mibextid=1");
        s.setNormalizedUrl("https://fb.watch/abcDEF_12");
        s.setPlatform(ImportPlatform.FACEBOOK);
        when(repository.findByIdForUpdate(5L)).thenReturn(Optional.of(s));
        importCreates(9L);
        List<String> probed = new ArrayList<>();
        VideoSuggestionServiceImpl withProbe = serviceWithProbe(u -> {
            probed.add(u);
            return Optional.empty();
        });

        withProbe.approve(5L, null, ADMIN);

        ArgumentCaptor<ImportUrlValidator.ImportUrl> url = ArgumentCaptor.forClass(ImportUrlValidator.ImportUrl.class);
        verify(importService).createResolved(url.capture(), any(), eq(ADMIN), eq(VideoVisibility.FEED));
        assertThat(url.getValue().sourceUrl()).isEqualTo("https://fb.watch/abcDEF_12/?mibextid=1");
        assertThat(url.getValue().normalizedUrl()).isEqualTo("https://fb.watch/abcDEF_12");
        assertThat(url.getValue().platform()).isEqualTo(ImportPlatform.FACEBOOK);
        assertThat(probed).isEmpty();
    }

    // ── approve ─────────────────────────────────────────────────────────────────

    @Test
    void approve_createsExactlyOneImportJob_linksIt_publishesEvent_wakesWorker() {
        VideoSuggestion s = pending(5);
        when(repository.findByIdForUpdate(5L)).thenReturn(Optional.of(s));
        when(userRepo.findAllById(any(Iterable.class))).thenReturn(List.of(user(USER, "bob@example.com")));
        importCreates(321L);

        SuggestionDto dto = service.approve(5L, "  New / title ", ADMIN);

        ArgumentCaptor<ImportUrlValidator.ImportUrl> url = ArgumentCaptor.forClass(ImportUrlValidator.ImportUrl.class);
        verify(importService, times(1)).createResolved(url.capture(), eq("New title"), eq(ADMIN), eq(VideoVisibility.FEED));
        assertThat(url.getValue().normalizedUrl()).isEqualTo(YT);
        assertThat(url.getValue().platform()).isEqualTo(s.getPlatform());
        verify(importService, never()).create(any(), any());

        assertThat(s.getStatus()).isEqualTo(SuggestionStatus.APPROVED);
        assertThat(s.getImportJobId()).isEqualTo(321L);
        assertThat(s.getReviewedBy()).isEqualTo(ADMIN);
        assertThat(s.getReviewedAt()).isNotNull();
        assertThat(s.getTitle()).isEqualTo("New title");
        assertThat(dto.getStatus()).isEqualTo(SuggestionStatus.APPROVED);
        assertThat(dto.getImportJobId()).isEqualTo(321L);
        assertThat(dto.getSuggesterName()).isEqualTo("bob");

        ArgumentCaptor<SuggestionReviewedEvent> event = ArgumentCaptor.forClass(SuggestionReviewedEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue()).isEqualTo(new SuggestionReviewedEvent(5L, USER, true, "New title", null));
        verify(importWorker).wakeUp();
    }

    @Test
    void approve_withoutOverride_keepsSuggestionTitle() {
        VideoSuggestion s = pending(5);
        when(repository.findByIdForUpdate(5L)).thenReturn(Optional.of(s));
        importCreates(1L);

        service.approve(5L, null, ADMIN);

        verify(importService).createResolved(any(), eq("Funny cat"), eq(ADMIN), eq(VideoVisibility.FEED));
        assertThat(s.getTitle()).isEqualTo("Funny cat");
    }

    @Test
    void approve_suggestionWithoutTitle_eventSnippetFallsBackToUrl() {
        VideoSuggestion s = pending(5);
        s.setTitle(null);
        when(repository.findByIdForUpdate(5L)).thenReturn(Optional.of(s));
        importCreates(1L);

        service.approve(5L, "  ", ADMIN);

        ArgumentCaptor<SuggestionReviewedEvent> event = ArgumentCaptor.forClass(SuggestionReviewedEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().snippet()).isEqualTo(YT);
    }

    @Test
    void approve_alreadyReviewed_409_andNothingCreated() {
        VideoSuggestion s = pending(5);
        s.setStatus(SuggestionStatus.APPROVED);
        when(repository.findByIdForUpdate(5L)).thenReturn(Optional.of(s));

        assertError(() -> service.approve(5L, null, ADMIN), HttpStatus.CONFLICT, "error.suggestion.notPending");
        verifyNoInteractions(importService);
        verify(eventPublisher, never()).publishEvent(any(Object.class));
        verify(importWorker, never()).wakeUp();
    }

    @Test
    void approve_importDisabled_503_beforeTouchingTheRow() {
        videoImportProps.setEnabled(false);

        assertError(() -> service.approve(5L, null, ADMIN), HttpStatus.SERVICE_UNAVAILABLE, "error.import.disabled");
        verifyNoInteractions(repository);
        verifyNoInteractions(importService);
    }

    @Test
    void approve_unknownId_404() {
        when(repository.findByIdForUpdate(anyLong())).thenReturn(Optional.empty());

        assertError(() -> service.approve(5L, null, ADMIN), HttpStatus.NOT_FOUND, "error.suggestion.notFound");
    }

    @Test
    void approve_importLineRejected_409WithImportKey_andSuggestionStaysPending() {
        VideoSuggestion s = pending(5);
        when(repository.findByIdForUpdate(5L)).thenReturn(Optional.of(s));
        when(importService.createResolved(any(), any(), eq(ADMIN), eq(VideoVisibility.FEED)))
                .thenReturn(CreateVideoImportResultDto.LineResult.builder().line(1).errorCode("DUPLICATE_ACTIVE").build());

        assertError(() -> service.approve(5L, null, ADMIN), HttpStatus.CONFLICT, "error.import.duplicateActive");

        assertThat(s.getStatus()).isEqualTo(SuggestionStatus.PENDING);
        assertThat(s.getImportJobId()).isNull();
        verify(repository, never()).save(any());
        verify(eventPublisher, never()).publishEvent(any(Object.class));
        verify(importWorker, never()).wakeUp();
    }

    @Test
    void approve_importLineErrors_mapToKeys() {
        for (String[] pair : new String[][]{{"INVALID_URL", "error.import.invalidUrl"}, {"WHATEVER", "error.import.failed"}}) {
            VideoSuggestion s = pending(5);
            when(repository.findByIdForUpdate(5L)).thenReturn(Optional.of(s));
            when(importService.createResolved(any(), any(), eq(ADMIN), eq(VideoVisibility.FEED)))
                    .thenReturn(CreateVideoImportResultDto.LineResult.builder().line(1).errorCode(pair[0]).build());

            assertError(() -> service.approve(5L, null, ADMIN), HttpStatus.CONFLICT, pair[1]);
        }
    }

    // ── reject ──────────────────────────────────────────────────────────────────

    @Test
    void reject_setsReasonAndNote_publishesEvent() {
        VideoSuggestion s = pending(6);
        when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(s));

        SuggestionDto dto = service.reject(6L, SuggestionRejectReason.COPYRIGHT, " claimed ", ADMIN);

        assertThat(s.getStatus()).isEqualTo(SuggestionStatus.REJECTED);
        assertThat(s.getRejectReason()).isEqualTo(SuggestionRejectReason.COPYRIGHT);
        assertThat(s.getRejectNote()).isEqualTo("claimed");
        assertThat(s.getReviewedBy()).isEqualTo(ADMIN);
        assertThat(s.getReviewedAt()).isNotNull();
        assertThat(dto.getRejectReason()).isEqualTo(SuggestionRejectReason.COPYRIGHT);
        assertThat(dto.getRejectNote()).isEqualTo("claimed");
        verify(eventPublisher).publishEvent(new SuggestionReviewedEvent(6L, USER, false, "Funny cat", "COPYRIGHT"));
        verifyNoInteractions(importService);
    }

    @Test
    void reject_otherWithoutNote_400() {
        assertError(() -> service.reject(6L, SuggestionRejectReason.OTHER, null, ADMIN),
                HttpStatus.BAD_REQUEST, "error.suggestion.noteRequired");
        assertError(() -> service.reject(6L, SuggestionRejectReason.OTHER, "   ", ADMIN),
                HttpStatus.BAD_REQUEST, "error.suggestion.noteRequired");
        verifyNoInteractions(repository);
    }

    @Test
    void reject_otherWithNote_ok_andOtherReasonsNeedNoNote() {
        when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(pending(6)));
        service.reject(6L, SuggestionRejectReason.OTHER, "because", ADMIN);

        VideoSuggestion s = pending(7);
        when(repository.findByIdForUpdate(7L)).thenReturn(Optional.of(s));
        service.reject(7L, SuggestionRejectReason.DUPLICATE, null, ADMIN);
        assertThat(s.getRejectNote()).isNull();
    }

    @Test
    void reject_alreadyReviewed_409() {
        VideoSuggestion s = pending(6);
        s.setStatus(SuggestionStatus.REJECTED);
        when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(s));

        assertError(() -> service.reject(6L, SuggestionRejectReason.DUPLICATE, null, ADMIN),
                HttpStatus.CONFLICT, "error.suggestion.notPending");
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    void reject_unknownId_404() {
        when(repository.findByIdForUpdate(anyLong())).thenReturn(Optional.empty());

        assertError(() -> service.reject(6L, SuggestionRejectReason.DUPLICATE, null, ADMIN),
                HttpStatus.NOT_FOUND, "error.suggestion.notFound");
        verify(userRepo, never()).findAllById(any(Iterable.class));
        verify(jobRepository, never()).existsByNormalizedUrlAndStatusIn(anyString(), anyCollection());
    }

    // ── reopen / re-review ──────────────────────────────────────────────────────

    private static VideoSuggestion rejected(long id, int rereviewCount) {
        VideoSuggestion s = pending(id);
        s.setStatus(SuggestionStatus.REJECTED);
        s.setRejectReason(SuggestionRejectReason.DUPLICATE);
        s.setRejectNote("dup");
        s.setReviewedBy(ADMIN);
        s.setReviewedAt(Instant.now());
        s.setRereviewCount(rereviewCount);
        return s;
    }

    private static VideoSuggestion approvedWithJob(long id, long jobId) {
        VideoSuggestion s = pending(id);
        s.setStatus(SuggestionStatus.APPROVED);
        s.setImportJobId(jobId);
        s.setReviewedBy(ADMIN);
        s.setReviewedAt(Instant.now());
        return s;
    }

    private static com.canhlabs.funnyapp.entity.VideoImportJob job(long id, ImportStatus status) {
        return com.canhlabs.funnyapp.entity.VideoImportJob.builder().id(id).status(status).build();
    }

    @Test
    void reopen_rejected_backToPending_decisionCleared() {
        VideoSuggestion s = rejected(6, 1);
        when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(s));

        SuggestionDto dto = service.reopen(6L, ADMIN);

        assertThat(s.getStatus()).isEqualTo(SuggestionStatus.PENDING);
        assertThat(s.getRejectReason()).isNull();
        assertThat(s.getRejectNote()).isNull();
        assertThat(s.getReviewedBy()).isNull();
        assertThat(s.getReviewedAt()).isNull();
        assertThat(s.getImportJobId()).isNull();
        assertThat(s.getRereviewCount()).isEqualTo(1); // an admin reopen does not count
        assertThat(dto.getStatus()).isEqualTo(SuggestionStatus.PENDING);
        assertThat(dto.isCanReopen()).isFalse();
        verify(repository).saveAndFlush(s);
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    void reopen_approvedWithFailedOrCancelledJob_detachesJob() {
        for (ImportStatus end : List.of(ImportStatus.FAILED, ImportStatus.CANCELLED)) {
            VideoSuggestion s = approvedWithJob(6, 9L);
            when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(s));
            when(jobRepository.findLockedById(9L)).thenReturn(Optional.of(job(9L, end)));

            service.reopen(6L, ADMIN);

            assertThat(s.getStatus()).isEqualTo(SuggestionStatus.PENDING);
            assertThat(s.getImportJobId()).isNull();
        }
        verify(jobRepository, times(2)).findLockedById(9L);
    }

    @Test
    void reopen_approvedWithDoneOrActiveJob_409CannotReopen() {
        for (ImportStatus status : List.of(ImportStatus.DONE, ImportStatus.PENDING, ImportStatus.DOWNLOADING,
                ImportStatus.UPLOADING)) {
            VideoSuggestion s = approvedWithJob(6, 9L);
            when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(s));
            when(jobRepository.findLockedById(9L)).thenReturn(Optional.of(job(9L, status)));

            assertError(() -> service.reopen(6L, ADMIN), HttpStatus.CONFLICT, "error.suggestion.cannotReopen");
            assertThat(s.getStatus()).isEqualTo(SuggestionStatus.APPROVED);
            assertThat(s.getImportJobId()).isEqualTo(9L);
        }
    }

    @Test
    void reopen_approvedWithMissingJob_409CannotReopen() {
        VideoSuggestion noJob = approvedWithJob(6, 9L);
        noJob.setImportJobId(null);
        when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(noJob));
        assertError(() -> service.reopen(6L, ADMIN), HttpStatus.CONFLICT, "error.suggestion.cannotReopen");

        when(repository.findByIdForUpdate(7L)).thenReturn(Optional.of(approvedWithJob(7, 10L)));
        when(jobRepository.findLockedById(10L)).thenReturn(Optional.empty());
        assertError(() -> service.reopen(7L, ADMIN), HttpStatus.CONFLICT, "error.suggestion.cannotReopen");
    }

    @Test
    void reopen_readsJobStatusUnderTheJobLock_notThroughPlainFindById() {
        when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(approvedWithJob(6, 9L)));
        when(jobRepository.findLockedById(9L)).thenReturn(Optional.of(job(9L, ImportStatus.FAILED)));

        service.reopen(6L, ADMIN);

        verify(jobRepository).findLockedById(9L);
        verify(jobRepository, never()).findById(anyLong());
    }

    @Test
    void reopen_thenRetryReactivatesDetachedJob_approveHitsDuplicateActive_noSecondJob() {
        VideoSuggestion s = approvedWithJob(6, 9L);
        when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(s));
        when(jobRepository.findLockedById(9L)).thenReturn(Optional.of(job(9L, ImportStatus.FAILED)));
        service.reopen(6L, ADMIN);
        // the retry runs on the detached job; approving must be refused by the import line, not create another job
        when(importService.createResolved(any(), any(), eq(ADMIN), eq(VideoVisibility.FEED))).thenReturn(
                CreateVideoImportResultDto.LineResult.builder().line(1)
                        .errorCode(VideoImportServiceImpl.DUPLICATE_ACTIVE).build());

        assertError(() -> service.approve(6L, null, ADMIN), HttpStatus.CONFLICT, "error.import.duplicateActive");
        assertThat(s.getStatus()).isEqualTo(SuggestionStatus.PENDING);
        assertThat(s.getImportJobId()).isNull();
        verify(importService, times(1)).createResolved(any(), any(), eq(ADMIN), eq(VideoVisibility.FEED));
    }

    @Test
    void reopen_pending_409AlreadyPending_unknown_404() {
        when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(pending(6)));
        assertError(() -> service.reopen(6L, ADMIN), HttpStatus.CONFLICT, "error.suggestion.alreadyPending");

        when(repository.findByIdForUpdate(8L)).thenReturn(Optional.empty());
        assertError(() -> service.reopen(8L, ADMIN), HttpStatus.NOT_FOUND, "error.suggestion.notFound");
        verify(repository, never()).saveAndFlush(any(VideoSuggestion.class));
    }

    @Test
    void reopen_duplicatePendingOrBlockingJob_409Duplicate() {
        when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(rejected(6, 0)));
        when(repository.existsByNormalizedUrlAndStatus(YT, SuggestionStatus.PENDING)).thenReturn(true);
        assertError(() -> service.reopen(6L, ADMIN), HttpStatus.CONFLICT, "error.suggestion.duplicate");

        when(repository.existsByNormalizedUrlAndStatus(YT, SuggestionStatus.PENDING)).thenReturn(false);
        when(jobRepository.existsByNormalizedUrlAndStatusIn(eq(YT), anyCollection())).thenReturn(true);
        assertError(() -> service.reopen(6L, ADMIN), HttpStatus.CONFLICT, "error.suggestion.duplicate");
        verify(repository, never()).saveAndFlush(any(VideoSuggestion.class));
    }

    @Test
    void reopen_losesRaceAgainstUniqueIndex_409Duplicate() {
        when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(rejected(6, 0)));
        when(repository.saveAndFlush(any(VideoSuggestion.class))).thenThrow(new DataIntegrityViolationException("uq"));

        assertError(() -> service.reopen(6L, ADMIN), HttpStatus.CONFLICT, "error.suggestion.duplicate");
    }

    @Test
    void requestRereview_owner_ok_passesTrimmedMessageAndCap() {
        VideoSuggestion before = rejected(6, 1);
        VideoSuggestion after = pending(6);
        after.setRereviewCount(2);
        after.setNote("please look again");
        when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(before));
        when(repository.requestRereview(eq(6L), eq(USER), eq("please look again"), eq(2), any(Instant.class))).thenReturn(1);
        when(repository.findById(6L)).thenReturn(Optional.of(after));

        SuggestionDto dto = service.requestRereview(6L, USER, "  please look again  ");

        assertThat(dto.getStatus()).isEqualTo(SuggestionStatus.PENDING);
        assertThat(dto.getRereviewCount()).isEqualTo(2);
        assertThat(dto.getNote()).isEqualTo("please look again");
        assertThat(dto.isCanRequestRereview()).isFalse();
        assertThat(dto.getImportJobId()).isNull();
    }

    @Test
    void requestRereview_blankOrNullMessage_passesNull() {
        when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(rejected(6, 0)));
        when(repository.requestRereview(anyLong(), anyLong(), any(), anyInt(), any(Instant.class))).thenReturn(1);
        when(repository.findById(6L)).thenReturn(Optional.of(pending(6)));

        service.requestRereview(6L, USER, "   ");
        service.requestRereview(6L, USER, null);

        verify(repository, times(2)).requestRereview(eq(6L), eq(USER), isNull(), eq(2), any(Instant.class));
    }

    @Test
    void requestRereview_thirdRequest_409Limit() {
        when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(rejected(6, 2)));

        assertError(() -> service.requestRereview(6L, USER, null), HttpStatus.CONFLICT, "error.suggestion.rereviewLimit");
        verify(repository, never()).requestRereview(anyLong(), anyLong(), any(), anyInt(), any(Instant.class));
    }

    @Test
    void requestRereview_nonOwnerOrUnknown_404() {
        when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(rejected(6, 0)));
        assertError(() -> service.requestRereview(6L, USER + 1, null), HttpStatus.NOT_FOUND, "error.suggestion.notFound");
        assertError(() -> service.requestRereview(6L, null, null), HttpStatus.NOT_FOUND, "error.suggestion.notFound");

        when(repository.findByIdForUpdate(8L)).thenReturn(Optional.empty());
        assertError(() -> service.requestRereview(8L, USER, null), HttpStatus.NOT_FOUND, "error.suggestion.notFound");
        verify(repository, never()).requestRereview(anyLong(), anyLong(), any(), anyInt(), any(Instant.class));
    }

    @Test
    void requestRereview_notRejected_409() {
        when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(pending(6)));
        assertError(() -> service.requestRereview(6L, USER, null), HttpStatus.CONFLICT, "error.suggestion.notRejected");

        when(repository.findByIdForUpdate(7L)).thenReturn(Optional.of(approvedWithJob(7, 9L)));
        assertError(() -> service.requestRereview(7L, USER, null), HttpStatus.CONFLICT, "error.suggestion.notRejected");
    }

    @Test
    void requestRereview_duplicate_409() {
        when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(rejected(6, 0)));
        when(repository.existsByNormalizedUrlAndStatus(YT, SuggestionStatus.PENDING)).thenReturn(true);
        assertError(() -> service.requestRereview(6L, USER, null), HttpStatus.CONFLICT, "error.suggestion.duplicate");

        when(repository.existsByNormalizedUrlAndStatus(YT, SuggestionStatus.PENDING)).thenReturn(false);
        when(repository.requestRereview(anyLong(), anyLong(), any(), anyInt(), any(Instant.class)))
                .thenThrow(new DataIntegrityViolationException("uq"));
        assertError(() -> service.requestRereview(6L, USER, null), HttpStatus.CONFLICT, "error.suggestion.duplicate");
    }

    @Test
    void requestRereview_guardedUpdateMatchesNothing_reportsWhyFromFreshRow() {
        when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(rejected(6, 0)));
        when(repository.requestRereview(anyLong(), anyLong(), any(), anyInt(), any(Instant.class))).thenReturn(0);

        when(repository.findById(6L)).thenReturn(Optional.of(rejected(6, 2)));
        assertError(() -> service.requestRereview(6L, USER, null), HttpStatus.CONFLICT, "error.suggestion.rereviewLimit");

        when(repository.findById(6L)).thenReturn(Optional.of(pending(6)));
        assertError(() -> service.requestRereview(6L, USER, null), HttpStatus.CONFLICT, "error.suggestion.notRejected");

        when(repository.findById(6L)).thenReturn(Optional.empty());
        assertError(() -> service.requestRereview(6L, USER, null), HttpStatus.NOT_FOUND, "error.suggestion.notFound");
    }

    @Test
    void requestRereview_rowVanishesAfterUpdate_404() {
        when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(rejected(6, 0)));
        when(repository.requestRereview(anyLong(), anyLong(), any(), anyInt(), any(Instant.class))).thenReturn(1);
        when(repository.findById(6L)).thenReturn(Optional.empty());

        assertError(() -> service.requestRereview(6L, USER, null), HttpStatus.NOT_FOUND, "error.suggestion.notFound");
    }

    @Test
    void mine_rejected_exposesRereviewState_notCanReopen() {
        when(repository.findByUserId(eq(USER), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(rejected(1, 1), rejected(2, 2))));

        List<SuggestionDto> content = service.mine(USER, null, 0, 20).getContent();

        assertThat(content.get(0).getRereviewCount()).isEqualTo(1);
        assertThat(content.get(0).isCanRequestRereview()).isTrue();
        assertThat(content.get(1).isCanRequestRereview()).isFalse();
        assertThat(content).allSatisfy(d -> assertThat(d.isCanReopen()).isFalse());
        verify(jobRepository, never()).findAllById(any());
    }

    @Test
    void mine_rejected_exposesMaxRereviewsFromTransition() {
        when(repository.findByUserId(eq(USER), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(rejected(1, 1))));

        SuggestionDto dto = service.mine(USER, null, 0, 20).getContent().get(0);

        assertThat(dto.getRereviewCount()).isEqualTo(1);
        assertThat(dto.getMaxRereviews()).isEqualTo(SuggestionTransition.MAX_REREVIEWS).isEqualTo(2);
    }

    @Test
    void list_canReopen_fromOneBatchedJobLookup() {
        VideoSuggestion failed = approvedWithJob(1, 10L);
        VideoSuggestion done = approvedWithJob(2, 11L);
        VideoSuggestion active = approvedWithJob(3, 12L);
        VideoSuggestion cancelled = approvedWithJob(4, 13L);
        when(repository.findAllPendingFirst(any(Pageable.class))).thenReturn(new PageImpl<>(
                List.of(pending(5), rejected(6, 0), failed, done, active, cancelled)));
        when(userRepo.findAllById(any(Iterable.class))).thenReturn(List.of(user(USER, "bob@example.com")));
        when(jobRepository.findAllById(anyCollection())).thenReturn(List.of(job(10L, ImportStatus.FAILED),
                job(11L, ImportStatus.DONE), job(12L, ImportStatus.DOWNLOADING), job(13L, ImportStatus.CANCELLED)));

        List<SuggestionDto> content = service.list(null, 0, 20).getContent();

        assertThat(content).extracting(SuggestionDto::isCanReopen)
                .containsExactly(false, true, true, false, false, true);
        verify(jobRepository, times(1)).findAllById(anyCollection());
    }

    @Test
    void list_noApprovedRows_skipsJobLookup() {
        when(repository.findAllPendingFirst(any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(pending(5), rejected(6, 0))));
        when(userRepo.findAllById(any(Iterable.class))).thenReturn(List.of(user(USER, "bob@example.com")));

        List<SuggestionDto> content = service.list(null, 0, 20).getContent();

        assertThat(content.get(1).isCanReopen()).isTrue();
        verify(jobRepository, never()).findAllById(any());
    }

    @Test
    void reject_result_canReopen() {
        when(repository.findByIdForUpdate(6L)).thenReturn(Optional.of(pending(6)));
        assertThat(service.reject(6L, SuggestionRejectReason.DUPLICATE, null, ADMIN).isCanReopen()).isTrue();
    }
}
