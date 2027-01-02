package com.canhlabs.funnyapp.service.video;

import com.canhlabs.funnyapp.service.aichat.analytics.AdminAnalyticsTools;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Counts accepted views in memory and writes them in batches: one transaction per video and Vietnam calendar day
 * ({@link ViewCountWriter}) every {@code app.views.flush-interval-ms} (default 5 s) and once more on shutdown.
 * <p>
 * Why: one UPDATE per view serialises every viewer of a popular video on the same row lock. Under load (or a cold
 * JVM) the lock holder waits for CPU before it can commit, the other UPDATEs hold every pool connection while they
 * wait, and the whole API runs out of connections (load test 2026-12-06, plan-cold-start-warmup). Batched, a view
 * request never touches the database. Trade-off: up to one interval of views is lost if the JVM is killed hard.
 */
@Slf4j
@Component
public class ViewCountBuffer {

    private final ViewCountWriter writer;
    private final Clock clock;
    private final Map<ViewKey, Long> pending = new ConcurrentHashMap<>();

    @Autowired
    public ViewCountBuffer(ViewCountWriter writer) {
        this(writer, Clock.systemUTC());
    }

    ViewCountBuffer(ViewCountWriter writer, Clock clock) {
        this.writer = writer;
        this.clock = clock;
    }

    /** Adds one view, dated now (the day of the view, not of the flush); atomic per video and day. */
    public void add(Long videoId) {
        if (videoId != null) {
            pending.merge(new ViewKey(videoId, LocalDate.now(clock.withZone(AdminAnalyticsTools.VN))), 1L, Long::sum);
        }
    }

    /**
     * Writes every pending count. {@code remove} takes a video's count atomically, so a view added meanwhile lands in a
     * new entry for the next flush. A failed write puts its count back to retry next time.
     */
    @Scheduled(fixedDelayString = "${app.views.flush-interval-ms:5000}",
            initialDelayString = "${app.views.flush-interval-ms:5000}")
    public void flush() {
        for (ViewKey key : pending.keySet()) {
            Long count = pending.remove(key);
            if (count == null || count <= 0) {
                continue;
            }
            try {
                writer.write(key.videoId(), key.day(), count);
            } catch (RuntimeException e) {
                pending.merge(key, count, Long::sum);
                log.warn("Could not write {} view(s) of video {} on {}; retrying next flush: {}", count, key.videoId(),
                        key.day(), e.toString());
            }
        }
    }

    /** Graceful shutdown writes what is still pending. */
    @PreDestroy
    public void flushOnShutdown() {
        flush();
    }

    /** Pending count for one video over all days (tests, diagnostics). */
    long pendingFor(Long videoId) {
        return pending.entrySet().stream().filter(e -> e.getKey().videoId().equals(videoId))
                .mapToLong(Map.Entry::getValue).sum();
    }

    private record ViewKey(Long videoId, LocalDate day) {
    }
}
