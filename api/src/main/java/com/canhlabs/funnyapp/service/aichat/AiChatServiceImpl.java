package com.canhlabs.funnyapp.service.aichat;

import com.canhlabs.funnyapp.client.OpenAiClient;
import com.canhlabs.funnyapp.client.OpenAiClient.ChatMessage;
import com.canhlabs.funnyapp.client.OpenAiClient.ChatResult;
import com.canhlabs.funnyapp.client.OpenAiClient.StreamControl;
import com.canhlabs.funnyapp.client.OpenAiClient.ToolCall;
import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.dto.aichat.AiChatRequest;
import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.dto.video.VideoDto;
import com.canhlabs.funnyapp.exception.CustomException;
import com.canhlabs.funnyapp.exception.OpenAiTimeoutException;
import com.canhlabs.funnyapp.repo.VideoEmbeddingRepository.NearestRow;
import com.canhlabs.funnyapp.utils.AdminRoles;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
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

    static final String UPSTREAM = "error.aiChat.upstream";
    static final String TIMEOUT = "error.aiChat.timeout";
    static final int MAX_TOOL_CALLS = 4;
    static final int MAX_ROUNDS = 3;
    private static final long EMITTER_SLACK_MS = 15_000L;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final String LIMIT_REACHED = "{\"error\":\"limit_reached\"}";

    private final AiChatQuotaService quota;
    private final OpenAiClient openAi;
    private final AiChatRetriever retriever;
    private final AiChatToolbox toolbox;
    private final AiChatUsageRecorder usage;
    private final AppProperties props;
    private final JsonMapper mapper;
    private final Executor executor;

    @Autowired
    public AiChatServiceImpl(AiChatQuotaService quota, OpenAiClient openAi, AiChatRetriever retriever,
                             AiChatToolbox toolbox, AiChatUsageRecorder usage, AppProperties props,
                             JsonMapper mapper) {
        this(quota, openAi, retriever, toolbox, usage, props, mapper, Thread::startVirtualThread);
    }

    AiChatServiceImpl(AiChatQuotaService quota, OpenAiClient openAi, AiChatRetriever retriever,
                      AiChatToolbox toolbox, AiChatUsageRecorder usage, AppProperties props,
                      JsonMapper mapper, Executor executor) {
        this.quota = quota;
        this.openAi = openAi;
        this.retriever = retriever;
        this.toolbox = toolbox;
        this.usage = usage;
        this.props = props;
        this.mapper = mapper;
        this.executor = executor;
    }

    @Override
    public SseEmitter stream(UserDetailDto user, AiChatRequest request) {
        AiChatRequestValidator.validate(request);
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
            candidates = retriever.retrieve(request, cfg, tokens -> embeddingTokens = tokens);
            candidateCount = candidates.size();
            Set<Long> candidateIds = candidates.stream().map(NearestRow::getVideoId).collect(Collectors.toSet());
            boolean analytics = AdminRoles.isAdmin(user) && cfg.isAnalyticsEnabled();
            boolean help = cfg.isHelpEnabled();
            List<ChatMessage> messages = AiChatPrompt.build(request, candidates,
                    analytics ? LocalDate.now(VN) : null, help);

            MarkerStream marker = new MarkerStream();
            if (!converse(cfg, messages, toolbox.offeredTools(analytics, help), marker)) {
                outcome = "aborted";
                return;
            }
            sendDelta(marker.finish());
            List<VideoDto> items = retriever.chooseVideos(marker.tail(), candidateIds,
                    cfg.getMaxSuggestions(), user.getId());
            suggested = items.size();
            if (!send("videos", Map.of("items", items))) {
                outcome = "aborted";
                return;
            }
            answered = true;
            recordUsage();
            if (!send("done", usage.donePayload(user))) {
                outcome = "aborted";
            }
        }

        /** Streams up to MAX_ROUNDS rounds, running tool calls between them; false when aborted. */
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
                candidatesCompacted = candidatesCompacted
                        || toolbox.compactAfterHelp(messages, requested, candidates);
                if (control.isCancelled() || sendFailed.get()) {
                    return false;
                }
            }
        }

        private String runTool(ToolCall call, int callsSoFar) {
            if (callsSoFar >= MAX_TOOL_CALLS) {
                return LIMIT_REACHED;
            }
            send("status", Map.of("tool", String.valueOf(call.name())));
            return toolbox.run(user, call, tokens -> embeddingTokens += tokens);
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
            // an answer that is only the <<VIDEOS>> line sends no delta but still counts as a message
            usage.recordUsage(user.getId(), embeddingTokens, firstDeltaSent.get() || answered, inTok, outTok);
        }

        private void finish() {
            try {
                if (firstDeltaSent.get() || embeddingTokens > 0) {
                    recordUsage();
                }
                long totalNanos = System.nanoTime() - startNanos;
                long firstMs = firstTokenNanos < 0 ? -1 : TimeUnit.NANOSECONDS.toMillis(firstTokenNanos - startNanos);
                usage.recordMetrics(outcome, firstMs, totalNanos);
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
