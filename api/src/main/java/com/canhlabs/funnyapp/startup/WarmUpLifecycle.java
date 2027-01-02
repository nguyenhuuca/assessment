package com.canhlabs.funnyapp.startup;

import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.dto.video.VideoDto;
import com.canhlabs.funnyapp.service.video.HlsPlaybackService;
import com.canhlabs.funnyapp.service.payment.PaymentOrderService;
import com.canhlabs.funnyapp.service.video.StreamVideoService;
import com.canhlabs.funnyapp.service.collection.VideoCollectionService;
import com.canhlabs.funnyapp.service.video.VideoReactionService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Warms the hot read paths in-process (guest, no HTTP) before Tomcat opens its port, so the first real requests meet
 * compiled code, full caches and open DB connections. Runs in {@link #start()} at a phase below the Boot web server
 * start/stop lifecycle. Every call is wrapped: a failure is logged at WARN and never blocks or fails startup.
 * Write paths (recordView, createOrder) are deliberately not touched. The feed is read through the public service
 * only, so it is warmed for the HLS flag value currently in effect.
 */
@Slf4j
@Component
public class WarmUpLifecycle implements SmartLifecycle {

    /**
     * Phase of Spring Boot's {@code WebServerStartStopLifecycle} (package-private class, so the value is copied):
     * {@code Integer.MAX_VALUE - 2048}. Lifecycles start in ascending phase order, so a lower phase runs earlier.
     */
    static final int WEB_SERVER_START_STOP_PHASE = Integer.MAX_VALUE - 2048;

    /** Starts before the web server, with room for other lifecycles in between. */
    static final int PHASE = WEB_SERVER_START_STOP_PHASE - 1024;

    static final int TOP_ITEMS = 10;

    private final StreamVideoService streamVideoService;
    private final VideoCollectionService videoCollectionService;
    private final VideoReactionService videoReactionService;
    private final HlsPlaybackService hlsPlaybackService;
    private final PaymentOrderService paymentOrderService;
    private final JsonMapper jsonMapper;
    private final AppProperties.Warmup settings;

    private volatile boolean running;

    public WarmUpLifecycle(StreamVideoService streamVideoService,
                           VideoCollectionService videoCollectionService,
                           VideoReactionService videoReactionService,
                           HlsPlaybackService hlsPlaybackService,
                           PaymentOrderService paymentOrderService,
                           JsonMapper jsonMapper,
                           AppProperties appProperties) {
        this.streamVideoService = streamVideoService;
        this.videoCollectionService = videoCollectionService;
        this.videoReactionService = videoReactionService;
        this.hlsPlaybackService = hlsPlaybackService;
        this.paymentOrderService = paymentOrderService;
        this.jsonMapper = jsonMapper;
        this.settings = appProperties.getWarmup();
    }

    @Override
    public void start() {
        try {
            if (settings.isEnabled()) {
                warmUp();
            } else {
                log.info("Warm-up disabled (app.warmup.enabled=false)");
            }
        } catch (RuntimeException e) {
            log.warn("Warm-up aborted: {}", e.toString());
        } finally {
            running = true;
        }
    }

    @Override
    public void stop() {
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return PHASE;
    }

    @Override
    public boolean isAutoStartup() {
        return true;
    }

    private void warmUp() {
        Run run = new Run(System.nanoTime(), settings.getMaxDuration().toNanos());

        List<VideoDto> feed = run.call("feed", streamVideoService::getVideosToStream);
        List<VideoDto> top = feed == null ? List.of() : feed.stream().limit(TOP_ITEMS).toList();
        readTargets(run, top, false);

        int rounds = 0;
        while (rounds < settings.getRounds() && !run.exhausted()) {
            run.json(run.call("feed", streamVideoService::getVideosToStream));
            readTargets(run, top, true);
            rounds++;
        }
        log.info("Warm-up done in {} ms: {} rounds, {} calls, {} failures{}",
                Duration.ofNanos(System.nanoTime() - run.started).toMillis(), rounds, run.calls, run.failures,
                run.exhausted() ? " (time budget spent)" : "");
    }

    /** One pass over the read targets; {@code serialize} also renders each result to JSON, as a response would. */
    private void readTargets(Run run, List<VideoDto> top, boolean serialize) {
        Object collections = run.call("collections", videoCollectionService::getPublic);
        if (serialize) {
            run.json(collections);
        }
        for (VideoDto video : top) {
            if (run.exhausted()) {
                return;
            }
            Object summary = run.call("reaction summary", () -> videoReactionService.getSummary(video.getId()));
            if (serialize) {
                run.json(summary);
            }
            if (video.getFileId() != null) {
                run.call("hls playlist", () -> hlsPlaybackService.findPlaylist(video.getFileId()));
            }
        }
        run.call("ordering enabled", paymentOrderService::isOrderingEnabled);
    }

    /** Counters and the time budget of one warm-up run. */
    private final class Run {
        private final long started;
        private final long budgetNanos;
        private int calls;
        private int failures;

        private Run(long started, long budgetNanos) {
            this.started = started;
            this.budgetNanos = budgetNanos;
        }

        boolean exhausted() {
            return System.nanoTime() - started >= budgetNanos;
        }

        <T> T call(String name, Callable<T> target) {
            calls++;
            try {
                return target.call();
            } catch (Exception e) {
                failures++;
                log.warn("Warm-up call '{}' failed: {}", name, e.toString());
                return null;
            }
        }

        void json(Object value) {
            if (value == null) {
                return;
            }
            try {
                jsonMapper.writeValueAsString(value);
            } catch (Exception e) {
                failures++;
                log.warn("Warm-up serialization failed: {}", e.toString());
            }
        }
    }
}
