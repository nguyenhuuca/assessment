package com.canhlabs.funnyapp.service.suggestion;

import com.canhlabs.funnyapp.client.VideoImportProperties;
import com.canhlabs.funnyapp.service.ingest.ImportUrlResolver;
import com.canhlabs.funnyapp.service.ingest.VideoImportServiceImpl;
import com.canhlabs.funnyapp.service.ingest.VideoImportWorker;
import com.canhlabs.funnyapp.dto.admin.CreateVideoImportResultDto;
import com.canhlabs.funnyapp.dto.suggestion.SuggestionDto;
import com.canhlabs.funnyapp.entity.User;
import com.canhlabs.funnyapp.entity.VideoSuggestion;
import com.canhlabs.funnyapp.enums.ImportStatus;
import com.canhlabs.funnyapp.enums.VideoVisibility;
import com.canhlabs.funnyapp.enums.SuggestionFilter;
import com.canhlabs.funnyapp.enums.SuggestionRejectReason;
import com.canhlabs.funnyapp.enums.SuggestionStatus;
import com.canhlabs.funnyapp.enums.SuggestionTransition;
import com.canhlabs.funnyapp.enums.SuggestionTransition.Refusal;
import com.canhlabs.funnyapp.event.SuggestionReviewedEvent;
import com.canhlabs.funnyapp.exception.CustomException;
import com.canhlabs.funnyapp.repo.SuggestionLiveRef;
import com.canhlabs.funnyapp.repo.UserRepo;
import com.canhlabs.funnyapp.repo.VideoImportJobRepository;
import com.canhlabs.funnyapp.repo.VideoSuggestionRepository;
import com.canhlabs.funnyapp.service.ingest.VideoImportService;
import com.canhlabs.funnyapp.utils.ImportUrlValidator;
import com.canhlabs.funnyapp.utils.NotificationText;
import com.canhlabs.funnyapp.utils.TitleSanitizer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

@Slf4j
@Service
public class VideoSuggestionServiceImpl implements VideoSuggestionService {

    static final int MAX_PAGE_SIZE = 50;
    static final Duration LIMIT_WINDOW = Duration.ofHours(24);
    /** An import job in one of these states already covers the URL. */
    static final List<ImportStatus> BLOCKING_IMPORT_STATUSES = blockingStatuses();

    static final String KEY_INVALID_URL = "error.suggestion.invalidUrl";
    static final String KEY_DUPLICATE = "error.suggestion.duplicate";
    static final String KEY_DAILY_LIMIT = "error.suggestion.dailyLimit";
    static final String KEY_NOT_FOUND = "error.suggestion.notFound";
    static final String KEY_NOTE_REQUIRED = "error.suggestion.noteRequired";
    static final String KEY_IMPORT_DISABLED = "error.import.disabled";
    static final String KEY_IMPORT_DUPLICATE = "error.import.duplicateActive";
    static final String KEY_IMPORT_INVALID_URL = "error.import.invalidUrl";
    static final String KEY_IMPORT_FAILED = "error.import.failed";

    private final VideoSuggestionRepository repository;
    private final VideoImportJobRepository jobRepository;
    private final VideoImportService importService;
    private final VideoImportWorker importWorker;
    private final ImportUrlResolver urlResolver;
    private final UserRepo userRepo;
    private final VideoImportProperties videoImportProps;
    private final VideoSuggestionProperties videoSuggestionProps;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate tx;

    public VideoSuggestionServiceImpl(VideoSuggestionRepository repository,
                                      VideoImportJobRepository jobRepository,
                                      VideoImportService importService,
                                      VideoImportWorker importWorker,
                                      ImportUrlResolver urlResolver,
                                      UserRepo userRepo,
                                      VideoImportProperties videoImportProps, VideoSuggestionProperties videoSuggestionProps,
                                      ApplicationEventPublisher eventPublisher,
                                      PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.jobRepository = jobRepository;
        this.importService = importService;
        this.importWorker = importWorker;
        this.urlResolver = urlResolver;
        this.userRepo = userRepo;
        this.videoImportProps = videoImportProps;
        this.videoSuggestionProps = videoSuggestionProps;
        this.eventPublisher = eventPublisher;
        this.tx = new TransactionTemplate(transactionManager);
    }

    private static List<ImportStatus> blockingStatuses() {
        List<ImportStatus> all = new ArrayList<>(ImportStatus.ACTIVE);
        all.add(ImportStatus.DONE);
        return List.copyOf(all);
    }

    // ── user ────────────────────────────────────────────────────────────────────

    @Override
    public SuggestionDto submit(Long userId, String url, String title, String note) {
        // quota first: resolving a share link calls Facebook, which an over-quota user must not trigger
        int limit = videoSuggestionProps.getDailyLimit();
        if (repository.countByUserIdAndCreatedAtAfter(userId, Instant.now().minus(LIMIT_WINDOW)) >= limit) {
            throw CustomException.of(HttpStatus.TOO_MANY_REQUESTS, 4291, KEY_DAILY_LIMIT, limit);
        }
        ImportUrlValidator.ImportUrl parsed = urlResolver.resolve(url)
                .orElseThrow(() -> error(HttpStatus.BAD_REQUEST, 4301, KEY_INVALID_URL));
        requireNoDuplicate(parsed.normalizedUrl());
        VideoSuggestion suggestion = VideoSuggestion.builder()
                .userId(userId)
                .sourceUrl(parsed.sourceUrl())
                .normalizedUrl(parsed.normalizedUrl())
                .platform(parsed.platform())
                .title(blankToNull(TitleSanitizer.sanitize(title)))
                .note(blankToNull(note == null ? null : note.trim()))
                .build();
        try {
            return toDto(repository.saveAndFlush(suggestion), null, null, false, false);
        } catch (DataIntegrityViolationException e) {
            // lost the race against the partial unique index on pending normalized_url
            throw duplicate();
        }
    }

    @Override
    public Page<SuggestionDto> mine(Long userId, SuggestionFilter filter, int page, int size) {
        Pageable newestFirst = PageRequest.of(Math.max(page, 0), clampSize(size),
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));
        Page<VideoSuggestion> result;
        if (filter == null) {
            result = repository.findByUserId(userId, newestFirst);
        } else if (filter == SuggestionFilter.LIVE) {
            result = repository.findLiveByUserId(userId, newestFirst);
        } else {
            result = repository.findByUserIdAndStatus(userId, SuggestionStatus.valueOf(filter.name()), newestFirst);
        }
        Map<Long, SuggestionLiveRef> live = liveRefs(result.getContent());
        return result.map(s -> toDto(s, live.get(s.getId()), null, false, false));
    }

    // ── admin ───────────────────────────────────────────────────────────────────

    @Override
    public Page<SuggestionDto> list(SuggestionFilter filter, int page, int size) {
        Pageable unsorted = PageRequest.of(Math.max(page, 0), clampSize(size)); // order is part of the queries
        Page<VideoSuggestion> result;
        if (filter == null) {
            result = repository.findAllPendingFirst(unsorted);
        } else if (filter == SuggestionFilter.LIVE) {
            result = repository.findAllLiveNewest(unsorted);
        } else {
            result = repository.findAllByStatusNewest(SuggestionStatus.valueOf(filter.name()), unsorted);
        }
        Map<Long, SuggestionLiveRef> live = liveRefs(result.getContent());
        Map<Long, String> names = suggesterNames(result.getContent());
        Map<Long, ImportStatus> jobStatuses = jobStatuses(result.getContent());
        return result.map(s -> toDto(s, live.get(s.getId()), names.get(s.getUserId()), true,
                SuggestionTransition.REOPEN.allowed(s.getStatus(), jobStatuses.get(s.getImportJobId()),
                        s.getRereviewCount())));
    }

    @Override
    public long pendingCount() {
        return repository.countByStatus(SuggestionStatus.PENDING);
    }

    @Override
    public SuggestionDto approve(Long id, String titleOverride, Long adminId) {
        if (!videoImportProps.isEnabled()) {
            throw error(HttpStatus.SERVICE_UNAVAILABLE, 4100, KEY_IMPORT_DISABLED);
        }
        SuggestionDto dto = inTx(() -> {
            VideoSuggestion s = lockPending(id, SuggestionTransition.APPROVE);
            String override = blankToNull(TitleSanitizer.sanitize(titleOverride));
            if (override != null) {
                s.setTitle(override);
            }
            s.setImportJobId(createImportJob(s, adminId));
            s.setStatus(SuggestionStatus.APPROVED);
            markReviewed(s, adminId);
            VideoSuggestion saved = repository.save(s);
            eventPublisher.publishEvent(new SuggestionReviewedEvent(
                    saved.getId(), saved.getUserId(), true, NotificationText.snippet(saved.getTitle(), saved.getSourceUrl()), null));
            return toDto(saved, null, suggesterNames(List.of(saved)).get(saved.getUserId()), true, false);
        });
        // the import created the job inside the transaction; wake the worker again now that it is visible
        importWorker.wakeUp();
        return dto;
    }

    @Override
    public SuggestionDto reject(Long id, SuggestionRejectReason reason, String note, Long adminId) {
        String cleanNote = blankToNull(note == null ? null : note.trim());
        if (reason == SuggestionRejectReason.OTHER && cleanNote == null) {
            throw error(HttpStatus.BAD_REQUEST, 4001, KEY_NOTE_REQUIRED);
        }
        return inTx(() -> {
            VideoSuggestion s = lockPending(id, SuggestionTransition.REJECT);
            s.setStatus(SuggestionStatus.REJECTED);
            s.setRejectReason(reason);
            s.setRejectNote(cleanNote);
            markReviewed(s, adminId);
            VideoSuggestion saved = repository.save(s);
            eventPublisher.publishEvent(new SuggestionReviewedEvent(
                    saved.getId(), saved.getUserId(), false, NotificationText.snippet(saved.getTitle(), saved.getSourceUrl()), reason == null ? null : reason.name()));
            return toDto(saved, null, suggesterNames(List.of(saved)).get(saved.getUserId()), true, true);
        });
    }

    @Override
    public SuggestionDto reopen(Long id, Long adminId) {
        return inTx(() -> {
            VideoSuggestion s = repository.findByIdForUpdate(id)
                    .orElseThrow(() -> error(HttpStatus.NOT_FOUND, 4042, KEY_NOT_FOUND));
            // the job row is locked, then its status re-read under the lock: a racing retry cannot slip in
            ImportStatus jobStatus = s.getStatus() == SuggestionStatus.APPROVED && s.getImportJobId() != null
                    ? jobRepository.findLockedById(s.getImportJobId()).map(j -> j.getStatus()).orElse(null)
                    : null;
            refuse(SuggestionTransition.REOPEN.check(s.getStatus(), jobStatus, s.getRereviewCount()));
            requireNoDuplicate(s.getNormalizedUrl());
            s.setStatus(SuggestionStatus.PENDING);
            s.setRejectReason(null);
            s.setRejectNote(null);
            s.setReviewedBy(null);
            s.setReviewedAt(null);
            s.setImportJobId(null);
            VideoSuggestion saved = saveOrDuplicate(s);
            return toDto(saved, null, suggesterNames(List.of(saved)).get(saved.getUserId()), true, false);
        });
    }

    @Override
    public SuggestionDto requestRereview(Long id, Long userId, String message) {
        String cleanMessage = blankToNull(message == null ? null : message.trim());
        return inTx(() -> {
            VideoSuggestion s = repository.findByIdForUpdate(id)
                    .filter(found -> userId != null && userId.equals(found.getUserId()))
                    .orElseThrow(() -> error(HttpStatus.NOT_FOUND, 4042, KEY_NOT_FOUND));
            requireRereviewable(s);
            requireNoDuplicate(s.getNormalizedUrl());
            int updated;
            try {
                updated = repository.requestRereview(id, userId, cleanMessage, SuggestionTransition.MAX_REREVIEWS, Instant.now());
            } catch (DataIntegrityViolationException e) {
                throw duplicate();
            }
            if (updated == 0) {
                // the guarded UPDATE found no row: say why from a fresh read
                repository.findById(id).ifPresent(VideoSuggestionServiceImpl::requireRereviewable);
                throw error(HttpStatus.NOT_FOUND, 4042, KEY_NOT_FOUND);
            }
            VideoSuggestion saved = repository.findById(id)
                    .orElseThrow(() -> error(HttpStatus.NOT_FOUND, 4042, KEY_NOT_FOUND));
            return toDto(saved, null, null, false, false);
        });
    }

    // ── helpers ─────────────────────────────────────────────────────────────────

    private VideoSuggestion lockPending(Long id, SuggestionTransition transition) {
        VideoSuggestion s = repository.findByIdForUpdate(id)
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, 4042, KEY_NOT_FOUND));
        refuse(transition.check(s.getStatus(), null, s.getRereviewCount()));
        return s;
    }

    private static void requireRereviewable(VideoSuggestion s) {
        refuse(SuggestionTransition.REREVIEW.check(s.getStatus(), null, s.getRereviewCount()));
    }

    private static void refuse(Optional<Refusal> refusal) {
        refusal.ifPresent(r -> {
            throw error(r.status(), r.subCode(), r.messageKey());
        });
    }

    /** Same rule as submit: another pending suggestion, or an import job that already covers the URL. */
    private void requireNoDuplicate(String normalizedUrl) {
        if (repository.existsByNormalizedUrlAndStatus(normalizedUrl, SuggestionStatus.PENDING)
                || jobRepository.existsByNormalizedUrlAndStatusIn(normalizedUrl, BLOCKING_IMPORT_STATUSES)) {
            throw duplicate();
        }
    }

    private VideoSuggestion saveOrDuplicate(VideoSuggestion s) {
        try {
            return repository.saveAndFlush(s);
        } catch (DataIntegrityViolationException e) {
            // lost the race against the partial unique index on pending normalized_url
            throw duplicate();
        }
    }

    /** Import job status per job id for the APPROVED suggestions of this page, in one query. */
    private Map<Long, ImportStatus> jobStatuses(Collection<VideoSuggestion> suggestions) {
        Set<Long> jobIds = new HashSet<>();
        for (VideoSuggestion s : suggestions) {
            if (s.getStatus() == SuggestionStatus.APPROVED && s.getImportJobId() != null) {
                jobIds.add(s.getImportJobId());
            }
        }
        Map<Long, ImportStatus> byId = new HashMap<>();
        if (jobIds.isEmpty()) {
            return byId;
        }
        jobRepository.findAllById(jobIds).forEach(j -> byId.put(j.getId(), j.getStatus()));
        return byId;
    }

    private static void markReviewed(VideoSuggestion s, Long adminId) {
        s.setReviewedBy(adminId);
        s.setReviewedAt(Instant.now());
    }

    /**
     * Exactly one job, scheduled now; a rejected import line (e.g. a racing active job) becomes a 409.
     * Runs under the suggestion's row lock: uses the URL resolved at submit, never a network call.
     */
    private Long createImportJob(VideoSuggestion s, Long adminId) {
        ImportUrlValidator.ImportUrl url =
                new ImportUrlValidator.ImportUrl(s.getSourceUrl(), s.getNormalizedUrl(), s.getPlatform(), null);
        CreateVideoImportResultDto.LineResult line = importService.createResolved(url, s.getTitle(), adminId, VideoVisibility.FEED);
        if (line.getJobId() == null) {
            throw error(HttpStatus.CONFLICT, 4094, importErrorKey(line.getErrorCode()));
        }
        return line.getJobId();
    }

    private static String importErrorKey(String code) {
        if (VideoImportServiceImpl.DUPLICATE_ACTIVE.equals(code)) {
            return KEY_IMPORT_DUPLICATE;
        }
        if (VideoImportServiceImpl.INVALID_URL.equals(code)) {
            return KEY_IMPORT_INVALID_URL;
        }
        return KEY_IMPORT_FAILED;
    }

    private <T> T inTx(Supplier<T> work) {
        return tx.execute(status -> work.get());
    }

    /** video_sources row per suggestion id, for the suggestions of this page, in one query. */
    private Map<Long, SuggestionLiveRef> liveRefs(Collection<VideoSuggestion> suggestions) {
        Set<Long> ids = new HashSet<>();
        for (VideoSuggestion s : suggestions) {
            if (s.getStatus() == SuggestionStatus.APPROVED && s.getImportJobId() != null) {
                ids.add(s.getId());
            }
        }
        Map<Long, SuggestionLiveRef> byId = new HashMap<>();
        if (ids.isEmpty()) {
            return byId;
        }
        for (SuggestionLiveRef ref : repository.findLiveRefs(ids)) {
            byId.putIfAbsent(ref.suggestionId(), ref);
        }
        return byId;
    }

    private Map<Long, String> suggesterNames(Collection<VideoSuggestion> suggestions) {
        Set<Long> userIds = new HashSet<>();
        suggestions.forEach(s -> userIds.add(s.getUserId()));
        Map<Long, String> names = new HashMap<>();
        if (userIds.isEmpty()) {
            return names;
        }
        for (User u : userRepo.findAllById(userIds)) {
            names.put(u.getId(), NotificationText.actorDisplay(u.getUserName()));
        }
        return names;
    }

    private static SuggestionDto toDto(VideoSuggestion s, SuggestionLiveRef live, String suggesterName,
                                    boolean admin, boolean canReopen) {
        return SuggestionDto.builder()
                .id(s.getId())
                .sourceUrl(s.getSourceUrl())
                .platform(s.getPlatform())
                .title(s.getTitle())
                .note(s.getNote())
                .status(s.getStatus())
                .live(live != null)
                .liveVideoId(live != null ? live.videoSourceId() : null)
                .liveFileId(live != null ? live.fileId() : null)
                .rejectReason(s.getRejectReason())
                .rejectNote(s.getRejectNote())
                .createdAt(s.getCreatedAt())
                .reviewedAt(s.getReviewedAt())
                .suggesterName(admin ? suggesterName : null)
                .importJobId(admin ? s.getImportJobId() : null)
                .rereviewCount(s.getRereviewCount())
                .maxRereviews(SuggestionTransition.MAX_REREVIEWS)
                .canRequestRereview(SuggestionTransition.REREVIEW.allowed(s.getStatus(), null, s.getRereviewCount()))
                .canReopen(admin && canReopen)
                .build();
    }

    private static int clampSize(int size) {
        return Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static CustomException duplicate() {
        return error(HttpStatus.CONFLICT, 4092, KEY_DUPLICATE);
    }

    private static CustomException error(HttpStatus status, int subCode, String key) {
        return CustomException.of(status, subCode, key);
    }
}
