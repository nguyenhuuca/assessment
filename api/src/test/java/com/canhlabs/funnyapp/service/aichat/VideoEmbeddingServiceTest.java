package com.canhlabs.funnyapp.service.aichat;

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
    FeedCache feedCache = new FeedCache();
    VideoEmbeddingService service;

    @BeforeEach
    void setUp() {
        props.setGptKey("sk-test");
        service = new VideoEmbeddingService(embeddings, videos, usage, openAi, props, feedCache);
        service.callIntervalMillis = 0;
        service.debounceMillis = 150;
    }

    private record Row(Long videoId, String title, String description) implements VideoEmbeddingRepository.StaleRow {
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
        public String getTextHash() {
            return null;
        }
    }

    private static VideoEmbeddingRepository.StaleRow row(long id, String title, String desc) {
        return new Row(id, title, desc);
    }

    @Test
    void syncStale_embedsReturnedRowsAndStoresHashVectorAndCost() {
        when(embeddings.findStale("text-embedding-3-small", 50)).thenReturn(List.of(row(1, "T", null)));
        when(openAi.embed("text-embedding-3-small", "T\n"))
                .thenReturn(new OpenAiClient.EmbeddingResult(new float[]{0.5f, -1f}, 1_000_000));

        var result = service.syncStale(50);

        assertThat(result).isEqualTo(new VideoEmbeddingService.SyncResult(1, 0));
        verify(embeddings).upsert(1L, "text-embedding-3-small", 2,
                "678f81a714fbc72030f82f9980054d5cf90e6f041a367f7da2f35b0f7dafb0e5", "[0.5,-1.0]");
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
        when(openAi.embed(anyString(), eq("a\nb"))).thenThrow(new IllegalStateException("boom"));
        when(openAi.embed(anyString(), eq("c\nd"))).thenReturn(new OpenAiClient.EmbeddingResult(new float[]{1f}, 3));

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
        assertThat(VideoEmbeddingService.sha256Hex(VideoEmbeddingService.textOf(null, null)))
                .isEqualTo("01ba4719c80b6fe911b091a7c05124b64eeece964e09c058ef8f9805daca546b");
        assertThat(VideoEmbeddingService.sha256Hex(
                VideoEmbeddingService.textOf("Tiên đề 🎬", "mô tả")))
                .isEqualTo("d7367a06f39f8fd6384054658a5d8fd2a0311b377d65cdfe4ea311f68f691963");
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
    void reindexOne_forcesReEmbedOfThatVideo() {
        VideoSource v = new VideoSource();
        v.setTitle("T");
        when(videos.findById(7L)).thenReturn(Optional.of(v));
        when(openAi.embed(anyString(), eq("T\n"))).thenReturn(new OpenAiClient.EmbeddingResult(new float[]{1f}, 1));

        assertThat(service.reindex(7L)).isEqualTo(1);

        verify(embeddings, timeout(3000)).upsert(eq(7L), anyString(), anyInt(), anyString(), anyString());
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
