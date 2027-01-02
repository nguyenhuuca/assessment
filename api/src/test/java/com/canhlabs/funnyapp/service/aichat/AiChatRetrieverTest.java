package com.canhlabs.funnyapp.service.aichat;

import com.canhlabs.funnyapp.client.OpenAiClient;
import com.canhlabs.funnyapp.client.OpenAiClient.EmbeddingResult;
import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.dto.aichat.AiChatRequest;
import com.canhlabs.funnyapp.entity.VideoSource;
import com.canhlabs.funnyapp.enums.VideoStatus;
import com.canhlabs.funnyapp.enums.VideoVisibility;
import com.canhlabs.funnyapp.repo.VideoEmbeddingRepository;
import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import com.canhlabs.funnyapp.service.video.HlsPlaybackService;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AiChatRetrieverTest {

    private final OpenAiClient openAi = mock(OpenAiClient.class);
    private final VideoEmbeddingRepository embeddings = mock(VideoEmbeddingRepository.class);
    private final VideoSourceRepository videos = mock(VideoSourceRepository.class);
    private final AiChatRetriever retriever =
            new AiChatRetriever(openAi, embeddings, videos, mock(HlsPlaybackService.class));
    private final AppProperties.AiChat cfg = new AppProperties().getAiChat();

    private static AiChatRequest request(String message) {
        AiChatRequest r = new AiChatRequest();
        r.setMessage(message);
        return r;
    }

    @Test
    void retrieve_embedsTheQuestionAndSearchesWithConfiguredTopK() {
        when(openAi.embed(anyString(), anyString())).thenReturn(new EmbeddingResult(new float[]{1f}, 9));
        List<Integer> tokens = new ArrayList<>();

        retriever.retrieve(request("cats"), cfg, tokens::add);

        assertThat(tokens).containsExactly(9);
        verify(openAi).embed(cfg.getEmbeddingModel(), "cats");
        verify(embeddings).nearest(anyString(), org.mockito.ArgumentMatchers.eq(cfg.getEmbeddingModel()),
                org.mockito.ArgumentMatchers.eq(cfg.getTopK()));
    }

    @Test
    void retrieve_reportsTokensEvenWhenTheSearchFails() {
        when(openAi.embed(anyString(), anyString())).thenReturn(new EmbeddingResult(new float[]{1f}, 9));
        when(embeddings.nearest(anyString(), anyString(), anyInt())).thenThrow(new IllegalStateException("db"));
        List<Integer> tokens = new ArrayList<>();

        assertThatThrownBy(() -> retriever.retrieve(request("q"), cfg, tokens::add))
                .isInstanceOf(IllegalStateException.class);
        assertThat(tokens).containsExactly(9);
    }

    @Test
    void chooseVideos_keepsOrderAndDropsHidden() {
        when(videos.findAllById(any())).thenReturn(List.of(
                video(1, VideoVisibility.HIDDEN), video(2, VideoVisibility.FEED)));

        assertThat(retriever.chooseVideos("[1,2]", Set.of(1L, 2L), 5, 7L))
                .extracting(v -> v.getId()).containsExactly(2L);
    }

    @Test
    void chooseVideos_brokenOrEmptyList_doesNotQuery() {
        assertThat(retriever.chooseVideos("nonsense", Set.of(1L), 5, 7L)).isEmpty();
        assertThat(retriever.chooseVideos("[]", Set.of(1L), 5, 7L)).isEmpty();
        verifyNoInteractions(videos);
    }

    private static VideoSource video(long id, VideoVisibility visibility) {
        return VideoSource.builder().id(id).sourceId("src" + id).title("T" + id).status(VideoStatus.PUBLISHED)
                .visibility(visibility).build();
    }
}
