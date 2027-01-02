package com.canhlabs.funnyapp.service.aichat.help;

import com.canhlabs.funnyapp.service.aichat.AiChatProperties;
import com.canhlabs.funnyapp.client.OpenAiClient;
import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.repo.AiChatUsageRepository;
import com.canhlabs.funnyapp.repo.HelpChunkRepository;
import com.canhlabs.funnyapp.service.aichat.VideoEmbeddingService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Keeps {@code help_chunks} in step with the {@code help/} classpath docs (plan-ai-help-docs D5): chunks every doc,
 * embeds new and changed chunks, deletes chunks that are gone. Doc text is never logged, only counts. The cost lands
 * on the system row (user 0) of {@code ai_chat_usage}.
 */
@Slf4j
@Service
public class HelpDocsService {

    /** Outcome of one sync. */
    public record SyncResult(int embedded, int failed, int deleted, int unchanged) {
    }

    /** A doc file read from the classpath; {@code source} is its path relative to {@code help/}. */
    record DocFile(String source, String content) {
    }

    private static final long SYSTEM_USER_ID = 0L;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final String PATTERN = "classpath*:help/**/*.md";

    private final HelpChunkRepository chunks;
    private final AiChatUsageRepository usage;
    private final OpenAiClient openAi;
    private final AppProperties props;
    private final AiChatProperties aiChatProps;
    private final ResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();

    /** Pause between embedding calls (at most 2 per second). */
    long callIntervalMillis = 500;

    public HelpDocsService(HelpChunkRepository chunks, AiChatUsageRepository usage, OpenAiClient openAi,
                           AppProperties props, AiChatProperties aiChatProps) {
        this.chunks = chunks;
        this.usage = usage;
        this.openAi = openAi;
        this.props = props;
        this.aiChatProps = aiChatProps;
    }

    /** Syncs once after startup on a virtual thread, so a slow embedding API never delays readiness. */
    @EventListener(ApplicationReadyEvent.class)
    public void syncOnStartup() {
        Thread.startVirtualThread(this::syncQuietly);
    }

    /** Admin re-index of all docs: drops every chunk and rebuilds them in the background. */
    public void reindexAll() {
        if (!keyConfigured()) {
            return;
        }
        chunks.deleteAllInBatch();
        Thread.startVirtualThread(this::syncQuietly);
    }

    private void syncQuietly() {
        try {
            syncHelp();
        } catch (RuntimeException e) {
            log.warn("Help docs sync failed: {}", e.getClass().getSimpleName());
        }
    }

    boolean keyConfigured() {
        String key = props.getGptKey();
        return key != null && !key.isBlank();
    }

    /** Embeds new and changed chunks and deletes stale ones; a failing chunk is skipped and retried by the next sync. */
    public SyncResult syncHelp() {
        if (!keyConfigured()) {
            return new SyncResult(0, 0, 0, 0);
        }
        List<HelpDocChunker.Chunk> wanted = new ArrayList<>();
        try {
            for (DocFile doc : readDocs()) {
                wanted.addAll(HelpDocChunker.chunk(doc.source(), doc.content()));
            }
        } catch (IOException e) {
            log.warn("Help docs could not be read: {}", e.getClass().getSimpleName());
            return new SyncResult(0, 0, 0, 0);
        }
        String model = aiChatProps.getEmbeddingModel();
        Map<String, HelpChunkRepository.KeyRow> existing = new HashMap<>();
        for (var row : chunks.listKeys()) {
            existing.put(row.getSource() + '\u0000' + row.getHeading() + '\u0000' + row.getPart(), row);
        }
        Set<String> kept = new HashSet<>();
        int embedded = 0;
        int failed = 0;
        int unchanged = 0;
        boolean first = true;
        for (var chunk : wanted) {
            kept.add(chunk.key());
            var row = existing.get(chunk.key());
            // audience is not in the hash, so a front-matter change from all to admin must still rewrite the row
            if (row != null && model.equals(row.getModel()) && chunk.hash().equals(row.getTextHash())
                    && chunk.audience().equals(row.getAudience())) {
                unchanged++;
                continue;
            }
            if (!first) {
                pause();
            }
            first = false;
            if (embedOne(chunk, model)) {
                embedded++;
            } else {
                failed++;
            }
        }
        List<Long> gone = new ArrayList<>();
        existing.forEach((k, row) -> {
            if (!kept.contains(k)) {
                gone.add(row.getId());
            }
        });
        if (!gone.isEmpty()) {
            chunks.deleteByIds(gone);
        }
        log.info("Help docs sync: embedded={}, failed={}, deleted={}, unchanged={}", embedded, failed, gone.size(),
                unchanged);
        return new SyncResult(embedded, failed, gone.size(), unchanged);
    }

    List<DocFile> readDocs() throws IOException {
        List<DocFile> docs = new ArrayList<>();
        for (Resource r : resolver.getResources(PATTERN)) {
            if (r.isReadable()) {
                docs.add(new DocFile(sourceOf(r.getURL().toString()),
                        new String(r.getInputStream().readAllBytes(), StandardCharsets.UTF_8)));
            }
        }
        docs.sort((a, b) -> a.source().compareTo(b.source()));
        return docs;
    }

    /** Path of a doc relative to {@code help/}, from its classpath URL (folder or jar). */
    static String sourceOf(String url) {
        String marker = "/classes/help/";
        int i = url.indexOf(marker);
        if (i >= 0) {
            return url.substring(i + marker.length());
        }
        int j = url.lastIndexOf("/help/");
        return j >= 0 ? url.substring(j + "/help/".length()) : url;
    }

    private boolean embedOne(HelpDocChunker.Chunk chunk, String model) {
        try {
            AiChatProperties cfg = aiChatProps;
            var result = openAi.embed(model, chunk.text());
            chunks.upsert(chunk.source(), chunk.heading(), chunk.part(), chunk.audience(), chunk.title(),
                    chunk.content(), chunk.hash(), model, VideoEmbeddingService.vectorLiteral(result.vector()));
            long cost = Math.round(result.promptTokens() * cfg.getPrice().getEmbedding());
            usage.increment(SYSTEM_USER_ID, LocalDate.now(VN), 0, result.promptTokens(), 0, cost);
            return true;
        } catch (RuntimeException e) {
            log.warn("Help chunk embedding failed for {}: {}", chunk.source(), e.getClass().getSimpleName());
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
