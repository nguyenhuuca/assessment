package com.canhlabs.funnyapp.service.video;

import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Counts accepted views in memory and writes them in batches: one {@code UPDATE … view_count + n} per video every
 * {@code app.views.flush-interval-ms} (default 5 s) and once more on shutdown.
 * <p>
 * Why: one UPDATE per view serialises every viewer of a popular video on the same row lock. Under load (or a cold
 * JVM) the lock holder waits for CPU before it can commit, the other UPDATEs hold every pool connection while they
 * wait, and the whole API runs out of connections (load test 2026-12-06, plan-cold-start-warmup). Batched, a view
 * request never touches the database. Trade-off: up to one interval of views is lost if the JVM is killed hard.
 */
@Slf4j
@Component
public class ViewCountBuffer {

    private final VideoSourceRepository repository;
    private final Map<Long, Long> pending = new ConcurrentHashMap<>();

    public ViewCountBuffer(VideoSourceRepository repository) {
        this.repository = repository;
    }

    /** Adds one view; atomic per video. */
    public void add(Long videoId) {
        if (videoId != null) {
            pending.merge(videoId, 1L, Long::sum);
        }
    }

    /**
     * Writes every pending count. {@code remove} takes a video's count atomically, so a view added meanwhile lands in a
     * new entry for the next flush. A failed write puts its count back to retry next time.
     */
    @Scheduled(fixedDelayString = "${app.views.flush-interval-ms:5000}",
            initialDelayString = "${app.views.flush-interval-ms:5000}")
    public void flush() {
        for (Long videoId : pending.keySet()) {
            Long count = pending.remove(videoId);
            if (count == null || count <= 0) {
                continue;
            }
            try {
                repository.addViewCount(videoId, count);
            } catch (RuntimeException e) {
                pending.merge(videoId, count, Long::sum);
                log.warn("Could not write {} view(s) of video {}; retrying next flush: {}", count, videoId, e.toString());
            }
        }
    }

    /** Graceful shutdown writes what is still pending. */
    @PreDestroy
    public void flushOnShutdown() {
        flush();
    }

    /** Pending count for one video (tests, diagnostics). */
    long pendingFor(Long videoId) {
        return pending.getOrDefault(videoId, 0L);
    }
}
