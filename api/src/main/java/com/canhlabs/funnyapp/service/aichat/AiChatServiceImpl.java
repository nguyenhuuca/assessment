package com.canhlabs.funnyapp.service.aichat;

import com.canhlabs.funnyapp.client.OpenAiClient;
import com.canhlabs.funnyapp.client.OpenAiClient.ChatMessage;
import com.canhlabs.funnyapp.client.OpenAiClient.ChatResult;
import com.canhlabs.funnyapp.client.OpenAiClient.EmbeddingResult;
import com.canhlabs.funnyapp.client.OpenAiClient.StreamControl;
import com.canhlabs.funnyapp.client.OpenAiClient.ToolCall;
import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.dto.aichat.AiChatRequest;
import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.dto.video.VideoDto;
import com.canhlabs.funnyapp.entity.VideoSource;
import com.canhlabs.funnyapp.enums.VideoStatus;
import com.canhlabs.funnyapp.enums.VideoVisibility;
import com.canhlabs.funnyapp.exception.CustomException;
import com.canhlabs.funnyapp.exception.OpenAiTimeoutException;
import com.canhlabs.funnyapp.repo.VideoEmbeddingRepository;
import com.canhlabs.funnyapp.repo.VideoEmbeddingRepository.NearestRow;
import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import com.canhlabs.funnyapp.service.video.HlsPlaybackService;
import com.canhlabs.funnyapp.service.aichat.analytics.AdminAnalyticsTools;
import com.canhlabs.funnyapp.service.aichat.analytics.AnalyticsToolCatalog;
import com.canhlabs.funnyapp.service.support.Converter;
import com.canhlabs.funnyapp.utils.AdminRoles;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * AI chat streaming (spec-ai-video-chat flows 1-3). Request-thread checks throw CustomException; the answer runs on a
 * virtual thread. Message text is never logged.
 */
@Slf4j
@Service
public class AiChatServiceImpl implements AiChatService {

    static final int MAX_TEXT = 2000;
    static final int MAX_HISTORY = 6;
    static final String UPSTREAM = "error.aiChat.upstream";
    static final String TIMEOUT = "error.aiChat.timeout";
    static final int MAX_TOOL_CALLS = 4;
    static final int MAX_ROUNDS = 3;
    private static final long EMITTER_SLACK_MS = 15_000L;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final String FORBIDDEN = "{\"error\":\"forbidden\"}";
    private static final String LIMIT_REACHED = "{\"error\":\"limit_reached\"}";

    private final AiChatQuotaService quota;
    private final OpenAiClient openAi;
    private final VideoEmbeddingRepository embeddings;
    private final VideoSourceRepository videos;
    private final HlsPlaybackService hls;
    private final AppProperties props;
    private final JsonMapper mapper;
    private final MeterRegistry meters;
    private final Executor executor;
    private final AdminAnalyticsTools analyticsTools;
    private final HelpSearchTool helpTool;

    @Autowired
    public AiChatServiceImpl(AiChatQuotaService quota, OpenAiClient openAi, VideoEmbeddingRepository embeddings,
                             VideoSourceRepository videos, HlsPlaybackService hls, AppProperties props,
                             JsonMapper mapper, MeterRegistry meters, AdminAnalyticsTools analyticsTools,
                             HelpSearchTool helpTool) {
        this(quota, openAi, embeddings, videos, hls, props, mapper, meters, analyticsTools, helpTool,
                Thread::startVirtualThread);
    }

    AiChatServiceImpl(AiChatQuotaService quota, OpenAiClient openAi, VideoEmbeddingRepository embeddings,
                      VideoSourceRepository videos, HlsPlaybackService hls, AppProperties props,
                      JsonMapper mapper, MeterRegistry meters, AdminAnalyticsTools analyticsTools,
                      HelpSearchTool helpTool, Executor executor) {
        this.analyticsTools = analyticsTools;
        this.helpTool = helpTool;
        this.quota = quota;
        this.openAi = openAi;
        this.embeddings = embeddings;
        this.videos = videos;
        this.hls = hls;
        this.props = props;
        this.mapper = mapper;
        this.meters = meters;
        this.executor = executor;
    }

    @Override
    public SseEmitter stream(UserDetailDto user, AiChatRequest request) {
        validate(request);
        quota.checkCanStart(user);
        Long userId = user.getId();
        if (!quota.tryLock(userId)) {
            throw CustomException.of(HttpStatus.CONFLICT, 409, "error.aiChat.busy");
        }
        SseEmitter emitter;
        boolean started;
        try {
            started = quota.tryStartStream();
        } catch (RuntimeException e) {
            quota.unlock(userId);
            throw e;
        }
        if (!started) {
            quota.unlock(userId);
            throw CustomException.of(HttpStatus.SERVICE_UNAVAILABLE, 503, "error.aiChat.disabled");
        }
        StreamControl control = new StreamControl();
        try {
            AppProperties.AiChat cfg = props.getAiChat();
            emitter = newEmitter(cfg.getTotalTimeout().toMillis() + EMITTER_SLACK_MS);
            emitter.onCompletion(control::cancel);
            emitter.onTimeout(control::cancel);
            emitter.onError(t -> control.cancel());
            SseEmitter target = emitter;
            executor.execute(() -> new Run(user, request, target, control).run());
        } catch (RuntimeException e) {
            quota.streamEnded();
            quota.unlock(userId);
            throw e;
        }
        return emitter;
    }

    SseEmitter newEmitter(long timeoutMs) {
        return new SseEmitter(timeoutMs);
    }

    static void validate(AiChatRequest request) {
        if (request == null || invalid(request.getMessage(), true)) {
            throw invalidRequest();
        }
        List<AiChatRequest.Turn> history = request.getHistory();
        if (history == null) {
            return;
        }
        if (history.size() > MAX_HISTORY) {
            throw invalidRequest();
        }
        for (AiChatRequest.Turn t : history) {
            if (t == null || !("user".equals(t.getRole()) || "assistant".equals(t.getRole()))
                    || invalid(t.getContent(), false)) {
                throw invalidRequest();
            }
        }
    }

    private static boolean invalid(String text, boolean mustHaveText) {
        return text == null || text.length() > MAX_TEXT || (mustHaveText && text.isBlank());
    }

    private static CustomException invalidRequest() {
        return CustomException.of(HttpStatus.BAD_REQUEST, 400, "error.aiChat.messageInvalid");
    }

    /** State and steps of one streamed answer. */
    private final class Run {
        private final UserDetailDto user;
        private final AiChatRequest request;
        private final SseEmitter emitter;
        private final StreamControl control;
        private final long startNanos = System.nanoTime();
        private final AtomicBoolean firstDeltaSent = new AtomicBoolean();
        private final AtomicBoolean sendFailed = new AtomicBoolean();
        private final AtomicBoolean recorded = new AtomicBoolean();
        private long firstTokenNanos = -1;
        private int embeddingTokens;
        private int candidateCount;
        private int suggested;
        private int inTok;
        private int outTok;
        private String outcome = "ok";
        private List<NearestRow> candidates = List.of();
        private boolean candidatesCompacted;
        private boolean answered;
        private int rounds;

        Run(UserDetailDto user, AiChatRequest request, SseEmitter emitter, StreamControl control) {
            this.user = user;
            this.request = request;
            this.emitter = emitter;
            this.control = control;
        }

        void run() {
            try {
                answer();
            } catch (OpenAiTimeoutException e) {
                fail(TIMEOUT, "timeout");
            } catch (RuntimeException e) {
                log.warn("AI_CHAT failed: {}", e.getClass().getSimpleName());
                fail(UPSTREAM, "upstream_error");
            } finally {
                finish();
            }
        }

        private void answer() {
            AppProperties.AiChat cfg = props.getAiChat();
            candidates = retrieve(cfg);
            candidateCount = candidates.size();
            Set<Long> candidateIds = candidates.stream().map(NearestRow::getVideoId).collect(Collectors.toSet());
            boolean analytics = AdminRoles.isAdmin(user) && cfg.isAnalyticsEnabled();
            boolean help = cfg.isHelpEnabled();
            List<ChatMessage> messages = AiChatPrompt.build(request, candidates,
                    analytics ? LocalDate.now(VN) : null, help);

            MarkerStream marker = new MarkerStream();
            if (!converse(cfg, messages, offeredTools(analytics, help), marker)) {
                outcome = "aborted";
                return;
            }
            sendDelta(marker.finish());
            List<VideoDto> items = chooseVideos(marker.tail(), candidateIds, cfg.getMaxSuggestions());
            suggested = items.size();
            if (!send("videos", Map.of("items", items))) {
                outcome = "aborted";
                return;
            }
            answered = true;
            recordUsage();
            var status = quota.snapshot(user);
            Map<String, Object> done = new LinkedHashMap<>();
            done.put("remaining", status.remaining());
            done.put("resetsAt", status.resetsAt().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
            if (!send("done", done)) {
                outcome = "aborted";
            }
        }

        /** Streams up to MAX_ROUNDS rounds, running tool calls between them; false when aborted. */
        private List<Map<String, Object>> offeredTools(boolean analytics, boolean help) {
            List<Map<String, Object>> tools = new ArrayList<>();
            if (help) {
                tools.add(HelpSearchTool.schema());
            }
            if (analytics) {
                tools.addAll(AnalyticsToolCatalog.tools());
            }
            return tools.isEmpty() ? null : tools;
        }

        private boolean converse(AppProperties.AiChat cfg, List<ChatMessage> messages,
                                 List<Map<String, Object>> tools, MarkerStream marker) {
            boolean withTools = tools != null;
            int calls = 0;
            for (int round = 1; ; round++) {
                boolean lastRound = round >= MAX_ROUNDS || calls >= MAX_TOOL_CALLS;
                ChatResult result = withTools
                        ? openAi.streamChat(cfg.getChatModel(), messages, 600, tools, lastRound ? "none" : "auto",
                                chunk -> sendDelta(marker.accept(chunk)), control)
                        : openAi.streamChat(cfg.getChatModel(), messages, 600,
                                chunk -> sendDelta(marker.accept(chunk)), control);
                rounds++;
                inTok += result.promptTokens();
                outTok += result.completionTokens();
                if (result.cancelled() || sendFailed.get() || control.isCancelled()) {
                    return false;
                }
                List<ToolCall> requested = result.toolCalls() == null ? List.of() : result.toolCalls();
                if (requested.isEmpty()) {
                    return true;
                }
                if (!withTools || lastRound) {
                    log.warn("ai.analytics tool call dropped user={}", user.getId());
                    return true;
                }
                messages.add(ChatMessage.assistantToolCalls(requested));
                for (ToolCall call : requested) {
                    messages.add(ChatMessage.toolResult(call.id(), runTool(call, calls)));
                    calls++;
                }
                compactCandidatesAfterHelp(messages, requested);
                if (control.isCancelled() || sendFailed.get()) {
                    return false;
                }
            }
        }

        /** After a search_help call the next rounds get only id + title per candidate (HD-F2: fewer input tokens). */
        private void compactCandidatesAfterHelp(List<ChatMessage> messages, List<ToolCall> requested) {
            if (candidatesCompacted || requested.stream().noneMatch(c -> HelpSearchTool.NAME.equals(c.name()))) {
                return;
            }
            messages.set(AiChatPrompt.CANDIDATE_INDEX,
                    new ChatMessage("system", AiChatPrompt.candidateBlock(candidates, true)));
            candidatesCompacted = true;
        }

        private String runTool(ToolCall call, int callsSoFar) {
            if (callsSoFar >= MAX_TOOL_CALLS) {
                return LIMIT_REACHED;
            }
            send("status", Map.of("tool", String.valueOf(call.name())));
            if (HelpSearchTool.NAME.equals(call.name())) {
                return helpTool.run(user, call.arguments(), tokens -> embeddingTokens += tokens);
            }
            if (!AdminRoles.isAdmin(user)) {
                log.warn("ai.analytics tool call dropped user={}", user.getId());
                return FORBIDDEN;
            }
            return analyticsTools.run(user, call.name(), call.arguments());
        }

        private List<NearestRow> retrieve(AppProperties.AiChat cfg) {
            List<String> userTexts = new ArrayList<>();
            if (request.getHistory() != null) {
                request.getHistory().stream().filter(t -> "user".equals(t.getRole()))
                        .forEach(t -> userTexts.add(t.getContent()));
            }
            userTexts.add(request.getMessage());
            String query = String.join("\n", userTexts.subList(Math.max(0, userTexts.size() - 2), userTexts.size()));
            EmbeddingResult emb = openAi.embed(cfg.getEmbeddingModel(), query);
            embeddingTokens = emb.promptTokens();
            return embeddings.nearest(VideoEmbeddingService.vectorLiteral(emb.vector()), cfg.getEmbeddingModel(),
                    cfg.getTopK());
        }

        private List<VideoDto> chooseVideos(String tail, Set<Long> candidateIds, int max) {
            Optional<List<Long>> parsed = VideoMarkerParser.parse(tail, candidateIds, max);
            if (parsed.isEmpty()) {
                log.warn("AI_CHAT bad-ids user={}", user.getId());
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
            return ids.stream().map(byId::get).filter(java.util.Objects::nonNull)
                    .map(v -> Converter.toVideoDto(v, hlsOn)).toList();
        }

        private void sendDelta(String text) {
            if (text.isEmpty() || sendFailed.get()) {
                return;
            }
            if (send("delta", Map.of("text", text)) && firstDeltaSent.compareAndSet(false, true)) {
                firstTokenNanos = System.nanoTime();
            }
        }

        private boolean send(String name, Object payload) {
            try {
                emitter.send(SseEmitter.event().name(name).data(mapper.writeValueAsString(payload)));
                return true;
            } catch (IOException | IllegalStateException e) {
                sendFailed.set(true);
                control.cancel();
                return false;
            }
        }

        private void fail(String code, String outcomeName) {
            outcome = outcomeName;
            if (!sendFailed.get()) {
                send("error", Map.of("code", code, "message", "The assistant could not answer"));
            }
        }

        private void recordUsage() {
            if (!recorded.compareAndSet(false, true)) {
                return;
            }
            try {
                if (embeddingTokens > 0) {
                    quota.recordEmbedding(user.getId(), embeddingTokens);
                }
                // an answer that is only the <<VIDEOS>> line sends no delta but still counts as a message
                boolean countMessage = firstDeltaSent.get() || answered;
                if (countMessage || inTok > 0 || outTok > 0) {
                    quota.record(user.getId(), countMessage, inTok, outTok);
                }
            } catch (RuntimeException e) {
                log.warn("AI_CHAT usage record failed: {}", e.getClass().getSimpleName());
            }
        }

        private void finish() {
            try {
                if (firstDeltaSent.get() || embeddingTokens > 0) {
                    recordUsage();
                }
                long totalNanos = System.nanoTime() - startNanos;
                long firstMs = firstTokenNanos < 0 ? -1 : TimeUnit.NANOSECONDS.toMillis(firstTokenNanos - startNanos);
                if (firstMs >= 0) {
                    Timer.builder("ai.chat.first_token").register(meters)
                            .record(Duration.ofMillis(firstMs));
                }
                Timer.builder("ai.chat.total").register(meters).record(Duration.ofNanos(totalNanos));
                meters.counter("ai.chat.requests", "outcome", outcome).increment();
                log.info("AI_CHAT message user={} candidates={} suggested={} inTok={} outTok={} rounds={} firstTokenMs={} totalMs={}",
                        user.getId(), candidateCount, suggested, inTok, outTok, rounds, firstMs,
                        TimeUnit.NANOSECONDS.toMillis(totalNanos));
            } finally {
                try {
                    emitter.complete();
                } catch (RuntimeException ignored) {
                    // already completed by timeout or client abort
                }
                quota.streamEnded();
                quota.unlock(user.getId());
            }
        }
    }
}
