package com.canhlabs.funnyapp.service.aichat;

import com.canhlabs.funnyapp.client.OpenAiClient;
import com.canhlabs.funnyapp.client.OpenAiClient.EmbeddingResult;
import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.dto.aichat.AiChatRequest;
import com.canhlabs.funnyapp.dto.video.VideoDto;
import com.canhlabs.funnyapp.entity.VideoSource;
import com.canhlabs.funnyapp.enums.VideoStatus;
import com.canhlabs.funnyapp.enums.VideoVisibility;
import com.canhlabs.funnyapp.repo.VideoEmbeddingRepository;
import com.canhlabs.funnyapp.repo.VideoEmbeddingRepository.NearestRow;
import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import com.canhlabs.funnyapp.service.support.Converter;
import com.canhlabs.funnyapp.service.video.HlsPlaybackService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;

/** Finds the candidate videos for a chat question and re-checks the ones the model picked. */
@Slf4j(topic = "com.canhlabs.funnyapp.service.aichat.AiChatServiceImpl")
@Component
class AiChatRetriever {

    private final OpenAiClient openAi;
    private final VideoEmbeddingRepository embeddings;
    private final VideoSourceRepository videos;
    private final HlsPlaybackService hls;

    AiChatRetriever(OpenAiClient openAi, VideoEmbeddingRepository embeddings, VideoSourceRepository videos,
                    HlsPlaybackService hls) {
        this.openAi = openAi;
        this.embeddings = embeddings;
        this.videos = videos;
        this.hls = hls;
    }

    /**
     * Nearest videos to the last two user messages. {@code onEmbeddingTokens} is called as soon as the embedding is
     * billed, so the tokens are recorded even when the search after it fails.
     */
    List<NearestRow> retrieve(AiChatRequest request, AppProperties.AiChat cfg, IntConsumer onEmbeddingTokens) {
        List<String> userTexts = new ArrayList<>();
        if (request.getHistory() != null) {
            request.getHistory().stream().filter(t -> "user".equals(t.getRole()))
                    .forEach(t -> userTexts.add(t.getContent()));
        }
        userTexts.add(request.getMessage());
        String query = String.join("\n", userTexts.subList(Math.max(0, userTexts.size() - 2), userTexts.size()));
        EmbeddingResult emb = openAi.embed(cfg.getEmbeddingModel(), query);
        onEmbeddingTokens.accept(emb.promptTokens());
        return embeddings.nearest(VideoEmbeddingService.vectorLiteral(emb.vector()), cfg.getEmbeddingModel(),
                cfg.getTopK());
    }

    /** Videos named by the marker tail, limited to candidates that are still published and not hidden. */
    List<VideoDto> chooseVideos(String tail, Set<Long> candidateIds, int max, Long userId) {
        Optional<List<Long>> parsed = VideoMarkerParser.parse(tail, candidateIds, max);
        if (parsed.isEmpty()) {
            log.warn("AI_CHAT bad-ids user={}", userId);
            return List.of();
        }
        List<Long> ids = parsed.get();
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<Long, VideoSource> byId = videos.findAllById(ids).stream()
                .filter(v -> v.getStatus() == VideoStatus.PUBLISHED && v.getVisibility() != VideoVisibility.HIDDEN)
                .collect(Collectors.toMap(VideoSource::getId, v -> v, (a, b) -> a));
        boolean hlsOn = hls.hlsEnabled();
        return ids.stream().map(byId::get).filter(Objects::nonNull)
                .map(v -> Converter.toVideoDto(v, hlsOn)).toList();
    }
}
