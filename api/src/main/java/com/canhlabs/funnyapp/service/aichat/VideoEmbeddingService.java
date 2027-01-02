package com.canhlabs.funnyapp.service.aichat;

import com.canhlabs.funnyapp.cache.FeedCache;
import com.canhlabs.funnyapp.client.OpenAiClient;
import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.repo.AiChatUsageRepository;
import com.canhlabs.funnyapp.repo.VideoEmbeddingRepository;
import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Keeps {@code video_embeddings} in step with the catalog (ADR-0044, FR-5/FR-6): embeds videos whose row is missing,
 * built by another model or from older text. Each sweep first writes missing thumbnail summaries
 * ({@link VideoSummaryService}), which join the embedded text. Titles, descriptions and summaries are never logged. The cost lands on the system
 * row (user 0) of {@code ai_chat_usage}.
 */
@Slf4j
@Service
public class VideoEmbeddingService {

    /** Outcome of one sweep. */
    public record SyncResult(int embedded, int failed) {
    }

    static final long SYSTEM_USER_ID = 0L;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final int SWEEP_BATCH = 50;

    private final VideoEmbeddingRepository embeddings;
    private final VideoSourceRepository videos;
    private final AiChatUsageRepository usage;
    private final OpenAiClient openAi;
    private final AppProperties props;
    private final AiChatProperties aiChatProps;
    private final VideoSummaryService summaries;

    /** Quiet period after the last feed invalidation before a sweep starts. */
    long debounceMillis = 5_000;
    /** Pause between embedding calls (at most 2 per second). */
    long callIntervalMillis = 500;

    private final AtomicLong lastInvalidation = new AtomicLong();
    private final AtomicBoolean sweepPending = new AtomicBoolean();

    public VideoEmbeddingService(VideoEmbeddingRepository embeddings, VideoSourceRepository videos,
                                 AiChatUsageRepository usage, OpenAiClient openAi, AppProperties props, AiChatProperties aiChatProps,
                                 FeedCache feedCache, VideoSummaryService summaries) {
        this.embeddings = embeddings;
        this.videos = videos;
        this.usage = usage;
        this.openAi = openAi;
        this.props = props;
        this.aiChatProps = aiChatProps;
        this.summaries = summaries;
        feedCache.onInvalidate(this::scheduleSweep);
    }

    /** Text that is embedded and hashed; must match the SQL formula in {@code VideoEmbeddingRepository.findStale}. */
    static String textOf(String title, String description, String summary) {
        return (title == null ? "" : title) + "\n" + (description == null ? "" : description)
                + "\n" + (summary == null ? "" : summary);
    }

    public static String sha256Hex(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String vectorLiteral(float[] v) {
        StringBuilder sb = new StringBuilder(v.length * 10).append('[');
        for (int i = 0; i < v.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(v[i]);
        }
        return sb.append(']').toString();
    }

    boolean keyConfigured() {
        String key = props.getGptKey();
        return key != null && !key.isBlank();
    }

    /** Embeds up to {@code limit} stale videos; a failing row is skipped and retried by the next sweep. */
    public SyncResult syncStale(int limit) {
        if (!keyConfigured()) {
            return new SyncResult(0, 0);
        }
        String model = aiChatProps.getEmbeddingModel();
        int embedded = 0;
        int failed = 0;
        boolean first = true;
        for (var row : embeddings.findStale(model, limit)) {
            if (!first) {
                pause();
            }
            first = false;
            if (embedOne(row.getVideoId(), textOf(row.getTitle(), row.getDescription(), row.getSummary()))) {
                embedded++;
            } else {
                failed++;
            }
        }
        if (embedded + failed > 0) {
            log.info("AI chat embedding sync: embedded={}, failed={}", embedded, failed);
        }
        return new SyncResult(embedded, failed);
    }

    /** One batch for the scheduled job: thumbnail summaries first, so the embeddings that follow include them. */
    public SyncResult syncBatch(int limit) {
        summaries.syncMissing(limit, this::pause);
        return syncStale(limit);
    }

    /**
     * Admin re-index: one video loses its summary and embedding, all videos lose their embeddings (summaries are kept);
     * the sweep then rebuilds what is missing.
     *
     * @return the number of videos queued
     */
    public int reindex(Long videoId) {
        if (!keyConfigured()) {
            return 0;
        }
        if (videoId != null) {
            var video = videos.findById(videoId);
            if (video.isEmpty()) {
                return 0;
            }
            summaries.forget(videoId);
            embeddings.deleteById(videoId);
            Thread.startVirtualThread(this::sweepAll);
            return 1;
        }
        long total = videos.count();
        embeddings.deleteAllInBatch();
        Thread.startVirtualThread(this::sweepAll);
        return (int) Math.min(total, Integer.MAX_VALUE);
    }

    /** Called on every feed invalidation: one sweep runs {@link #debounceMillis} after the last one. Never blocks. */
    void scheduleSweep() {
        lastInvalidation.set(System.nanoTime());
        if (!keyConfigured() || !sweepPending.compareAndSet(false, true)) {
            return;
        }
        Thread.startVirtualThread(() -> {
            try {
                long quiet;
                while ((quiet = debounceMillis - (System.nanoTime() - lastInvalidation.get()) / 1_000_000) > 0) {
                    Thread.sleep(quiet);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                sweepPending.set(false);
                return;
            }
            sweepPending.set(false);
            sweepAll();
        });
    }

    private void sweepAll() {
        try {
            VideoSummaryService.SyncResult s;
            do {
                s = summaries.syncMissing(SWEEP_BATCH, this::pause);
            } while (s.written() > 0 && s.written() + s.failed() >= SWEEP_BATCH);
            SyncResult r;
            do {
                r = syncStale(SWEEP_BATCH);
            } while (r.embedded() > 0 && r.embedded() + r.failed() >= SWEEP_BATCH);
        } catch (RuntimeException e) {
            log.warn("AI chat embedding sweep failed: {}", e.getClass().getSimpleName());
        }
    }

    private boolean embedOne(Long videoId, String text) {
        try {
            AiChatProperties cfg = aiChatProps;
            var result = openAi.embed(cfg.getEmbeddingModel(), text);
            embeddings.upsert(videoId, cfg.getEmbeddingModel(), result.vector().length, sha256Hex(text),
                    vectorLiteral(result.vector()));
            long cost = Math.round(result.promptTokens() * cfg.getPrice().getEmbedding());
            usage.increment(SYSTEM_USER_ID, LocalDate.now(VN), 0, result.promptTokens(), 0, cost);
            return true;
        } catch (RuntimeException e) {
            log.warn("AI chat embedding failed for video {}: {}", videoId, e.getClass().getSimpleName());
            return false;
        }
    }

    private void pause() {
        try {
            Thread.sleep(callIntervalMillis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
