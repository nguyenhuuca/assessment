package com.canhlabs.funnyapp.service.aichat;

import com.canhlabs.funnyapp.cache.TestCaches;
import com.canhlabs.funnyapp.cache.FeedCache;
import com.canhlabs.funnyapp.client.OpenAiClient;
import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.entity.VideoSource;
import com.canhlabs.funnyapp.repo.AiChatUsageRepository;
import com.canhlabs.funnyapp.repo.VideoEmbeddingRepository;
import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class VideoEmbeddingServiceTest {

    VideoEmbeddingRepository embeddings = mock(VideoEmbeddingRepository.class);
    VideoSourceRepository videos = mock(VideoSourceRepository.class);
    AiChatUsageRepository usage = mock(AiChatUsageRepository.class);
    OpenAiClient openAi = mock(OpenAiClient.class);
    AppProperties props = new AppProperties();
    AiChatProperties aiChatProps = new AiChatProperties();
    FeedCache feedCache = new FeedCache(TestCaches.factory());
    VideoSummaryService summaries = mock(VideoSummaryService.class);
    VideoEmbeddingService service;

    @BeforeEach
    void setUp() {
        props.setGptKey("sk-test");
        when(summaries.syncMissing(anyInt(), any())).thenReturn(new VideoSummaryService.SyncResult(0, 0));
        service = new VideoEmbeddingService(embeddings, videos, usage, openAi, props, aiChatProps, feedCache, summaries);
        service.callIntervalMillis = 0;
        service.debounceMillis = 150;
    }

    private record Row(Long videoId, String title, String description, String summary)
            implements VideoEmbeddingRepository.StaleRow {
        @Override
        public Long getVideoId() {
            return videoId;
        }

        @Override
        public String getTitle() {
            return title;
        }

        @Override
        public String getDescription() {
            return description;
        }

        @Override
        public String getSummary() {
            return summary;
        }

        @Override
        public String getTextHash() {
            return null;
        }
    }

    private static VideoEmbeddingRepository.StaleRow row(long id, String title, String desc) {
        return new Row(id, title, desc, null);
    }

    @Test
    void syncStale_embedsTheThumbnailSummaryToo() {
        when(embeddings.findStale(anyString(), anyInt())).thenReturn(List.of(new Row(4L, "T", null, "núi sương")));
        when(openAi.embed(anyString(), eq("T\n\nnúi sương"))).thenReturn(new OpenAiClient.EmbeddingResult(new float[]{1f}, 2));

        assertThat(service.syncStale(50)).isEqualTo(new VideoEmbeddingService.SyncResult(1, 0));
    }

    @Test
    void syncBatch_writesSummariesThenEmbeds() {
        when(embeddings.findStale(anyString(), anyInt())).thenReturn(List.of());

        assertThat(service.syncBatch(50)).isEqualTo(new VideoEmbeddingService.SyncResult(0, 0));

        var order = org.mockito.Mockito.inOrder(summaries, embeddings);
        order.verify(summaries).syncMissing(eq(50), any());
        order.verify(embeddings).findStale(anyString(), eq(50));
    }

    @Test
    void sweep_writesSummariesBeforeEmbedding() {
        when(embeddings.findStale(anyString(), anyInt())).thenReturn(List.of());

        feedCache.invalidate();

        var order = org.mockito.Mockito.inOrder(summaries, embeddings);
        order.verify(summaries, timeout(3000)).syncMissing(eq(50), any());
        order.verify(embeddings, timeout(3000)).findStale(anyString(), anyInt());
    }

    @Test
    void syncStale_embedsReturnedRowsAndStoresHashVectorAndCost() {
        when(embeddings.findStale("text-embedding-3-small", 50)).thenReturn(List.of(row(1, "T", null)));
        when(openAi.embed("text-embedding-3-small", "T\n\n"))
                .thenReturn(new OpenAiClient.EmbeddingResult(new float[]{0.5f, -1f}, 1_000_000));

        var result = service.syncStale(50);

        assertThat(result).isEqualTo(new VideoEmbeddingService.SyncResult(1, 0));
        verify(embeddings).upsert(1L, "text-embedding-3-small", 2,
                "82f4643a79f0b6ec66a1b686828358dd908a63f7931f7411bcf81e82b0c7d739", "[0.5,-1.0]");
        verify(usage).increment(eq(0L), any(LocalDate.class), eq(0), eq(1_000_000L), eq(0L), eq(20_000L));
    }

    @Test
    void syncStale_nothingStale_makesNoCalls() {
        when(embeddings.findStale(anyString(), anyInt())).thenReturn(List.of());

        assertThat(service.syncStale(50)).isEqualTo(new VideoEmbeddingService.SyncResult(0, 0));

        verifyNoInteractions(openAi, usage);
    }

    @Test
    void syncStale_failingRowIsSkippedAndOthersContinue() {
        when(embeddings.findStale(anyString(), anyInt())).thenReturn(List.of(row(1, "a", "b"), row(2, "c", "d")));
        when(openAi.embed(anyString(), eq("a\nb\n"))).thenThrow(new IllegalStateException("boom"));
        when(openAi.embed(anyString(), eq("c\nd\n"))).thenReturn(new OpenAiClient.EmbeddingResult(new float[]{1f}, 3));

        assertThat(service.syncStale(50)).isEqualTo(new VideoEmbeddingService.SyncResult(1, 1));

        verify(embeddings, never()).upsert(eq(1L), anyString(), anyInt(), anyString(), anyString());
        verify(embeddings).upsert(eq(2L), anyString(), eq(1), anyString(), eq("[1.0]"));
    }

    @Test
    void syncStale_blankKey_makesNoCalls() {
        props.setGptKey(" ");

        assertThat(service.syncStale(50)).isEqualTo(new VideoEmbeddingService.SyncResult(0, 0));

        verifyNoInteractions(embeddings, openAi, usage);
    }

    @Test
    void hash_matchesSqlFormulaForNullAndUnicode() {
        assertThat(VideoEmbeddingService.sha256Hex(VideoEmbeddingService.textOf(null, null, null)))
                .isEqualTo("75a11da44c802486bc6f65640aa48a730f0f684c5c07a42ba3cd1735eb3fb070");
        assertThat(VideoEmbeddingService.sha256Hex(
                VideoEmbeddingService.textOf("Tiên đề 🎬", "mô tả", "núi sương")))
                .isEqualTo("078be55f71c8a6e0a54611c4e81677648461804259fdb54396535c9c7a00bfc5");
    }

    @Test
    void burstOfInvalidations_runsOneSweep() {
        when(embeddings.findStale(anyString(), anyInt())).thenReturn(List.of());

        for (int i = 0; i < 20; i++) {
            feedCache.invalidate();
        }

        verify(embeddings, timeout(3000).times(1)).findStale(anyString(), anyInt());
        sleep(300);
        verify(embeddings, times(1)).findStale(anyString(), anyInt());
    }

    @Test
    void invalidation_blankKey_schedulesNothing() {
        props.setGptKey("");

        feedCache.invalidate();
        sleep(400);

        verifyNoInteractions(embeddings, openAi);
    }

    @Test
    void reindexOne_dropsSummaryAndEmbeddingThenSweeps() {
        VideoSource v = new VideoSource();
        v.setTitle("T");
        when(videos.findById(7L)).thenReturn(Optional.of(v));
        when(embeddings.findStale(anyString(), anyInt())).thenReturn(List.of());

        assertThat(service.reindex(7L)).isEqualTo(1);

        verify(summaries).forget(7L);
        verify(embeddings).deleteById(7L);
        verify(embeddings, timeout(3000)).findStale(anyString(), anyInt());
    }

    @Test
    void reindexOne_unknownVideo_queuesNothing() {
        when(videos.findById(7L)).thenReturn(Optional.empty());

        assertThat(service.reindex(7L)).isZero();

        verifyNoInteractions(openAi);
    }

    @Test
    void reindexAll_dropsRowsAndSweeps() {
        when(videos.count()).thenReturn(3L);
        when(embeddings.findStale(anyString(), anyInt())).thenReturn(List.of());

        assertThat(service.reindex(null)).isEqualTo(3);

        verify(embeddings).deleteAllInBatch();
        verify(embeddings, timeout(3000)).findStale(anyString(), anyInt());
    }

    @Test
    void reindex_blankKey_isNoop() {
        props.setGptKey(null);

        assertThat(service.reindex(null)).isZero();

        verifyNoInteractions(embeddings, videos);
    }

    @Test
    void vectorLiteral_formatsBrackets() {
        assertThat(VideoEmbeddingService.vectorLiteral(new float[]{1f, 2.5f})).isEqualTo("[1.0,2.5]");
        assertThat(VideoEmbeddingService.vectorLiteral(new float[0])).isEqualTo("[]");
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
