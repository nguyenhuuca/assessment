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
import com.canhlabs.funnyapp.enums.CommentStatus;
import com.canhlabs.funnyapp.enums.HlsStatus;
import com.canhlabs.funnyapp.enums.VideoStatus;
import com.canhlabs.funnyapp.enums.VideoVisibility;
import com.canhlabs.funnyapp.exception.ResourceNotFoundException;
import com.canhlabs.funnyapp.exception.CustomException;
import com.canhlabs.funnyapp.repo.UserRepo;
import com.canhlabs.funnyapp.repo.VideoCategoryRepository;
import com.canhlabs.funnyapp.repo.VideoCommentRepository;
import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import com.canhlabs.funnyapp.service.ingest.VideoStorageService;
import com.canhlabs.funnyapp.utils.Contract;
import com.canhlabs.funnyapp.utils.LikePattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Service
@Slf4j
public class AdminVideoServiceImpl implements AdminVideoService {

    private static final String DRIVE_SOURCE = "google_drive";
    private static final int MAX_TITLE = 200;
    private static final int MAX_DESC = 2000;
    static final int MAX_STORY = 5000;
    private static final int MAX_ID_DIGITS = 18;

    private VideoSourceRepository videoSourceRepository;
    private UserRepo userRepo;
    private VideoCommentRepository commentRepository;
    private VideoStorageService videoStorageService;
    private HlsStorage hlsStorage;
    private HlsTranscodeWorker hlsWorker;
    private DriveFileLocks driveFileLocks;
    private FeedCache feedCache;
    private PlaylistCache playlistCache;
    private ReactionSummaryCache reactionSummaryCache;
    private VideoCategoryRepository videoCategoryRepository;

    @Autowired
    public void injectVideoCategoryRepository(VideoCategoryRepository videoCategoryRepository) {
        this.videoCategoryRepository = videoCategoryRepository;
    }

    @Autowired
    public void injectReactionSummaryCache(ReactionSummaryCache reactionSummaryCache) {
        this.reactionSummaryCache = reactionSummaryCache;
    }

    @Autowired
    public void injectFeedCache(FeedCache feedCache) {
        this.feedCache = feedCache;
    }

    @Autowired
    public void injectPlaylistCache(PlaylistCache playlistCache) {
        this.playlistCache = playlistCache;
    }

    @Autowired
    public void injectHlsStorage(HlsStorage hlsStorage) {
        this.hlsStorage = hlsStorage;
    }

    @Autowired
    public void injectHlsWorker(HlsTranscodeWorker hlsWorker) {
        this.hlsWorker = hlsWorker;
    }

    @Autowired
    public void injectDriveFileLocks(DriveFileLocks driveFileLocks) {
        this.driveFileLocks = driveFileLocks;
    }

    @Autowired
    public void injectVideoStorageService(VideoStorageService videoStorageService) {
        this.videoStorageService = videoStorageService;
    }

    @Autowired
    public void injectVideoSourceRepository(VideoSourceRepository videoSourceRepository) {
        this.videoSourceRepository = videoSourceRepository;
    }

    @Autowired
    public void injectUserRepo(UserRepo userRepo) {
        this.userRepo = userRepo;
    }

    @Autowired
    public void injectVideoCommentRepository(VideoCommentRepository commentRepository) {
        this.commentRepository = commentRepository;
    }

    @Override
    public Page<AdminVideoDto> getVideos(VideoStatus status, String q, Pageable pageable) {
        return getVideos(status, q, null, pageable);
    }

    @Override
    public Page<AdminVideoDto> getVideos(VideoStatus status, String q, String categoryFilter, Pageable pageable) {
        Page<VideoSource> page;
        if (categoryFilter != null && !categoryFilter.isBlank()) {
            page = videoSourceRepository.findAll(categorySpec(categoryFilter.trim()).and(
                    q == null || q.isBlank() ? statusSpec(status) : searchSpec(status, q)), pageable);
        } else if (q == null || q.isBlank()) {
            page = (status != null)
                    ? videoSourceRepository.findAllByStatus(status, pageable)
                    : videoSourceRepository.findAll(pageable);
        } else {
            page = videoSourceRepository.findAll(searchSpec(status, q), pageable);
        }
        return page.map(this::toDto);
    }

    static final String CATEGORY_NONE = "none";

    /** {@code "none"} = uncategorized, otherwise a numeric category id (ADR-0048). */
    private static Specification<VideoSource> categorySpec(String filter) {
        if (CATEGORY_NONE.equals(filter)) {
            return (root, query, cb) -> cb.isNull(root.get("categoryId"));
        }
        Contract.require(filter.length() <= MAX_ID_DIGITS && filter.chars().allMatch(c -> c >= '0' && c <= '9'),
                "category must be 'none' or a category id");
        long categoryId = Long.parseLong(filter);
        return (root, query, cb) -> cb.equal(root.get("categoryId"), categoryId);
    }

    private static Specification<VideoSource> statusSpec(VideoStatus status) {
        return (root, query, cb) -> status == null ? cb.conjunction() : cb.equal(root.get("status"), status);
    }

    private static Specification<VideoSource> searchSpec(VideoStatus status, String q) {
        return (root, query, cb) -> {
            String pattern = LikePattern.contains(q);
            List<Predicate> match = new ArrayList<>();
            match.add(cb.like(cb.lower(root.get("title")), pattern, LikePattern.ESCAPE));
            match.add(cb.like(cb.lower(root.get("sourceId")), pattern, LikePattern.ESCAPE));
            String term = q.trim();
            if (term.length() <= MAX_ID_DIGITS && term.chars().allMatch(c -> c >= '0' && c <= '9')) {
                match.add(cb.equal(root.get("id"), Long.parseLong(term)));
            }
            Predicate any = cb.or(match.toArray(new Predicate[0]));
            return status == null ? any : cb.and(cb.equal(root.get("status"), status), any);
        };
    }

    @Override
    public boolean updateStatus(Long id, VideoStatus status) {
        VideoSource source = videoSourceRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found: " + id));
        if (source.getStatus() == status) {
            return false;
        }
        source.setStatus(status);
        videoSourceRepository.save(source);
        feedCache.invalidate();
        playlistCache.invalidateAll();
        reactionSummaryCache.invalidateAll();
        return true;
    }

    @Override
    public void updatePriority(Long id, int priority) {
        Contract.require(priority >= 0 && priority <= 9999, "Priority must be between 0 and 9999");
        VideoSource source = videoSourceRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found: " + id));
        source.setPriority(priority);
        videoSourceRepository.save(source);
        feedCache.invalidate();
    }

    /**
     * Not routed through TitleSanitizer: that one strips characters such as ':' and '?' and cuts at 120
     * because it builds Drive file names, while this is a display title the admin chose on purpose.
     * The only cache holding a title or description is the feed cache.
     * A cleared description is stored as null and stays empty (poem descriptions are turned off, see
     * StreamVideoService.updateDesc()).
     */
    @Override
    public void updateDetails(Long id, String title, String description, String story) {
        String newTitle = title == null ? "" : title.trim();
        Contract.require(!newTitle.isEmpty() && newTitle.length() <= MAX_TITLE,
                "Title is required and must be at most " + MAX_TITLE + " characters");
        String newDesc = description == null || description.isBlank() ? null : description.trim();
        Contract.require(newDesc == null || newDesc.length() <= MAX_DESC,
                "Description must be at most " + MAX_DESC + " characters");
        String newStory = story == null || story.isBlank() ? null : story.strip();
        Contract.require(newStory == null || newStory.length() <= MAX_STORY,
                "Story must be at most " + MAX_STORY + " characters");
        VideoSource source = videoSourceRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found: " + id));
        if (story == null) {
            newStory = source.getStory();
        }
        if (newTitle.equals(source.getTitle()) && Objects.equals(newDesc, source.getDesc())
                && Objects.equals(newStory, source.getStory())) {
            return;
        }
        source.setTitle(newTitle);
        source.setDesc(newDesc);
        source.setStory(newStory);
        videoSourceRepository.save(source);
        feedCache.invalidate();
    }

    /** Only the feed cache holds {@code VideoDto.category}. */
    @Override
    public boolean updateCategory(Long id, Long categoryId) {
        if (categoryId != null && !videoCategoryRepository.existsById(categoryId)) {
            CustomException.raiseErr("Category not found: " + categoryId);
        }
        VideoSource source = videoSourceRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found: " + id));
        if (Objects.equals(source.getCategoryId(), categoryId)) {
            return false;
        }
        source.setCategoryId(categoryId);
        videoSourceRepository.save(source);
        feedCache.invalidate();
        return true;
    }

    @Override
    public boolean updateVisibility(Long id, VideoVisibility visibility) {
        VideoSource source = videoSourceRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found: " + id));
        if (source.getVisibility() == visibility) {
            return false;
        }
        source.setVisibility(visibility);
        videoSourceRepository.save(source);
        feedCache.invalidate();
        playlistCache.invalidateAll();
        reactionSummaryCache.invalidateAll();
        return true;
    }

    @Override
    public void deleteVideo(Long id, boolean deleteLocalFile, boolean deleteDriveFile) {
        VideoSource source = videoSourceRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found: " + id));
        if (deleteDriveFile && DRIVE_SOURCE.equals(source.getSourceType())) {
            videoStorageService.deleteDriveFile(source.getSourceId());
        }
        if (deleteLocalFile) {
            videoStorageService.deleteIfEligible(source.getSourceId());
        }
        deleteHlsDirectory(source.getSourceId());
        videoSourceRepository.deleteById(id);
        feedCache.invalidate();
        playlistCache.invalidateAll();
        reactionSummaryCache.invalidateAll();
    }

    @Override
    public AdminHlsStatusDto enableHls(Long id) {
        VideoSource source = findDriveSource(id);
        HlsStatus current = source.getHlsStatus();
        if (current == HlsStatus.NONE || current == HlsStatus.ERROR) {
            source.setHlsStatus(HlsStatus.PENDING);
            source.setHlsError(null);
            videoSourceRepository.save(source);
            hlsWorker.wakeUp();
        }
        feedCache.invalidate();
        return toHlsDto(source);
    }

    @Override
    public AdminHlsStatusDto disableHls(Long id) {
        VideoSource source = findDriveSource(id);
        source.setHlsStatus(HlsStatus.NONE);
        source.setHlsError(null);
        videoSourceRepository.save(source);
        deleteHlsDirectory(source.getSourceId());
        feedCache.invalidate();
        playlistCache.invalidateAll();
        return toHlsDto(source);
    }

    private VideoSource findDriveSource(Long id) {
        VideoSource source = videoSourceRepository.findById(id)
                .orElseThrow(() -> CustomException.of(HttpStatus.NOT_FOUND, 404, "error.video.notFound"));
        if (!DRIVE_SOURCE.equals(source.getSourceType())) {
            throw CustomException.of(HttpStatus.BAD_REQUEST, 400, "error.hls.notDriveVideo");
        }
        return source;
    }

    /**
     * Removes the rendition directory under the file lock. When a download or a transcode holds the lock,
     * that holder cleans up (BR-10, FR-4) and the startup sweep removes anything left (BR-11).
     */
    private void deleteHlsDirectory(String fileId) {
        if (!HlsStorage.isValidFileId(fileId) || !driveFileLocks.tryClaim(fileId)) {
            return;
        }
        try {
            hlsStorage.delete(fileId);
        } finally {
            driveFileLocks.release(fileId);
        }
    }

    private static AdminHlsStatusDto toHlsDto(VideoSource source) {
        return AdminHlsStatusDto.builder()
                .id(source.getId())
                .hlsStatus(source.getHlsStatus())
                .hlsError(source.getHlsError())
                .build();
    }

    @Override
    public AdminStatsDto getStats() {
        long total = videoSourceRepository.count();
        long pending = videoSourceRepository.countByStatus(VideoStatus.PENDING);
        long flagged = videoSourceRepository.countByStatus(VideoStatus.FLAGGED);
        long totalUsers = userRepo.count();
        return AdminStatsDto.builder()
                .totalVideos(total)
                .totalUsers(totalUsers)
                .pendingCount(pending)
                .flaggedCount(flagged)
                .totalComments(commentRepository.count())
                .removedComments(commentRepository.countByStatus(CommentStatus.REMOVED))
                .totalFileSize(videoSourceRepository.sumFileSize())
                .build();
    }

    private AdminVideoDto toDto(VideoSource v) {
        return AdminVideoDto.builder()
                .id(v.getId())
                .title(v.getTitle())
                .description(v.getDesc())
                .thumbnailPath(v.getThumbnailPath())
                .status(v.getStatus())
                .visibility(v.getVisibility())
                .viewCount(v.getViewCount())
                .fileSize(v.getFileSize())
                .priority(v.getPriority())
                .createdAt(v.getCreatedAt())
                .hlsStatus(DRIVE_SOURCE.equals(v.getSourceType()) ? v.getHlsStatus() : null)
                .hlsError(DRIVE_SOURCE.equals(v.getSourceType()) ? v.getHlsError() : null)
                .categoryId(v.getCategoryId())
                .story(v.getStory())
                .build();
    }
}
