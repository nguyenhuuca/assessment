package com.canhlabs.funnyapp.service.impl;

import com.canhlabs.funnyapp.cache.ReactionSummaryCache;
import com.canhlabs.funnyapp.dto.reaction.ReactionSummaryDto;
import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.enums.ReactionType;
import com.canhlabs.funnyapp.enums.VideoStatus;
import com.canhlabs.funnyapp.enums.VideoVisibility;
import com.canhlabs.funnyapp.exception.CustomException;
import com.canhlabs.funnyapp.repo.VideoReactionRepository;
import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import com.canhlabs.funnyapp.service.VideoReactionService;
import com.canhlabs.funnyapp.utils.AppUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class VideoReactionServiceImpl implements VideoReactionService {

    private final VideoReactionRepository reactionRepository;
    private final VideoSourceRepository videoSourceRepository;
    private final ReactionSummaryCache summaryCache;
    private final TransactionTemplate readTx;

    public VideoReactionServiceImpl(VideoReactionRepository reactionRepository,
                                    VideoSourceRepository videoSourceRepository,
                                    ReactionSummaryCache summaryCache,
                                    PlatformTransactionManager transactionManager) {
        this.reactionRepository = reactionRepository;
        this.videoSourceRepository = videoSourceRepository;
        this.summaryCache = summaryCache;
        this.readTx = new TransactionTemplate(transactionManager);
        this.readTx.setReadOnly(true);
    }

    /** Not transactional: a cache hit must not open a transaction; a miss loads inside a read-only one. */
    @Override
    public ReactionSummaryDto getSummary(Long videoId) {
        if (videoId == null) {
            throw notFound();
        }
        ReactionSummaryCache.Summary shared = summaryCache.get(videoId, () -> readTx.execute(status -> loadShared(videoId)));
        if (shared == null || !shared.exists()) {
            throw notFound();
        }
        UserDetailDto user = AppUtils.getCurrentUser();
        ReactionType mine = user == null || user.getId() == null ? null
                : reactionRepository.findReaction(user.getId(), videoId).orElse(null);
        return toDto(videoId, shared.likeCount(), shared.dislikeCount(), mine);
    }

    @Override
    @Transactional
    public ReactionSummaryDto react(Long videoId, ReactionType type) {
        UserDetailDto user = requireUser();
        requireVideo(videoId);
        reactionRepository.upsert(user.getId(), videoId, type.name());
        summaryCache.evict(videoId);
        return buildSummary(videoId, user.getId());
    }

    @Override
    @Transactional
    public ReactionSummaryDto removeReaction(Long videoId) {
        UserDetailDto user = requireUser();
        requireVideo(videoId);
        reactionRepository.deleteByIdUserIdAndIdVideoId(user.getId(), videoId);
        summaryCache.evict(videoId);
        return buildSummary(videoId, user.getId());
    }

    private UserDetailDto requireUser() {
        UserDetailDto user = AppUtils.getCurrentUser();
        if (user == null || user.getId() == null) {
            throw CustomException.of(HttpStatus.UNAUTHORIZED, 401, "error.auth.required");
        }
        return user;
    }

    private static CustomException notFound() {
        return CustomException.of(HttpStatus.NOT_FOUND, 404, "error.video.notFound");
    }

    private void requireVideo(Long videoId) {
        if (videoId == null || !videoSourceRepository.existsByIdAndVisibilityNotAndStatus(videoId, VideoVisibility.HIDDEN, VideoStatus.PUBLISHED)) {
            throw notFound();
        }
    }

    private ReactionSummaryCache.Summary loadShared(Long videoId) {
        if (!videoSourceRepository.existsByIdAndVisibilityNotAndStatus(videoId, VideoVisibility.HIDDEN, VideoStatus.PUBLISHED)) {
            return new ReactionSummaryCache.Summary(false, 0, 0);
        }
        long likes = 0;
        long dislikes = 0;
        for (VideoReactionRepository.ReactionCount row : reactionRepository.countByReaction(videoId)) {
            if (row.getReaction() == ReactionType.LIKE) {
                likes = row.getTotal();
            } else if (row.getReaction() == ReactionType.DISLIKE) {
                dislikes = row.getTotal();
            }
        }
        return new ReactionSummaryCache.Summary(true, likes, dislikes);
    }

    /** Fresh read inside the writer's transaction, so the response shows the caller's own change. */
    private ReactionSummaryDto buildSummary(Long videoId, Long userId) {
        ReactionSummaryCache.Summary shared = loadShared(videoId);
        ReactionType mine = reactionRepository.findReaction(userId, videoId).orElse(null);
        return toDto(videoId, shared.likeCount(), shared.dislikeCount(), mine);
    }

    private static ReactionSummaryDto toDto(Long videoId, long likes, long dislikes, ReactionType mine) {
        return ReactionSummaryDto.builder()
                .videoId(videoId)
                .likeCount(likes)
                .dislikeCount(dislikes)
                .myReaction(mine)
                .build();
    }
}
