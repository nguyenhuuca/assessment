package com.canhlabs.funnyapp.service.aichat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.canhlabs.funnyapp.client.OpenAiClient;
import com.canhlabs.funnyapp.client.OpenAiClient.ChatResult;
import com.canhlabs.funnyapp.client.OpenAiClient.EmbeddingResult;
import com.canhlabs.funnyapp.client.OpenAiClient.StreamControl;
import com.canhlabs.funnyapp.dto.aichat.AiChatRequest;
import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.entity.VideoSource;
import com.canhlabs.funnyapp.enums.VideoStatus;
import com.canhlabs.funnyapp.enums.VideoVisibility;
import com.canhlabs.funnyapp.exception.CustomException;
import com.canhlabs.funnyapp.exception.OpenAiTimeoutException;
import com.canhlabs.funnyapp.exception.OpenAiUpstreamException;
import com.canhlabs.funnyapp.repo.VideoEmbeddingRepository;
import com.canhlabs.funnyapp.repo.VideoEmbeddingRepository.NearestRow;
import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import com.canhlabs.funnyapp.service.video.HlsPlaybackService;
import com.canhlabs.funnyapp.service.aichat.analytics.AdminAnalyticsTools;
import com.canhlabs.funnyapp.client.OpenAiClient.ToolCall;
import com.canhlabs.funnyapp.client.OpenAiClient.ChatMessage;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiChatServiceImplTest {

    private static final long USER_ID = 7L;
    private static final Pattern EVENT = Pattern.compile("event:(\\w+)");

    private final UserDetailDto user = UserDetailDto.builder().id(USER_ID).email("u@x.com").role("USER").build();
    private AiChatQuotaService quota;
    private OpenAiClient openAi;
    private VideoEmbeddingRepository embeddings;
    private VideoSourceRepository videos;
    private HlsPlaybackService hls;
    private SseEmitter emitter;
    private SimpleMeterRegistry meters;
    private AiChatServiceImpl service;
    private AdminAnalyticsTools tools;
    private HelpSearchTool helpTool;
    private AiChatProperties aiChatProps;
    private ListAppender<ILoggingEvent> logs;
    private Logger logger;

    @BeforeEach
    void setUp() throws Exception {
        aiChatProps = new AiChatProperties();
        aiChatProps.setEnabled(true);
        tools = mock(AdminAnalyticsTools.class);
        helpTool = mock(HelpSearchTool.class);
        aiChatProps.setHelpEnabled(false);
        quota = mock(AiChatQuotaService.class);
        when(quota.tryLock(USER_ID)).thenReturn(true);
        when(quota.tryStartStream()).thenReturn(true);
        when(quota.snapshot(any())).thenReturn(new QuotaStatus(true, false, 20, 3, 17,
                OffsetDateTime.parse("2026-12-10T00:00:00+07:00")));
        openAi = mock(OpenAiClient.class);
        when(openAi.embed(anyString(), anyString())).thenReturn(new EmbeddingResult(new float[]{0.5f, 0.25f}, 11));
        embeddings = mock(VideoEmbeddingRepository.class);
        List<NearestRow> rows = List.of(row(1, "Cats"), row(2, "Dogs"), row(3, "Birds"));
        when(embeddings.nearest(anyString(), anyString(), anyInt())).thenReturn(rows);
        videos = mock(VideoSourceRepository.class);
        when(videos.findAllById(any())).thenAnswer(inv -> {
            List<VideoSource> found = new ArrayList<>();
            for (Object id : (Iterable<?>) inv.getArgument(0)) {
                found.add(video((Long) id, VideoStatus.PUBLISHED, VideoVisibility.FEED));
            }
            return found;
        });
        hls = mock(HlsPlaybackService.class);
        emitter = mock(SseEmitter.class);
        meters = new SimpleMeterRegistry();
        service = new AiChatServiceImpl(quota, openAi, retriever(), toolbox(), recorder(), aiChatProps, JsonMapper.builder().build(),
                Runnable::run) {
            @Override
            SseEmitter newEmitter(long timeoutMs) {
                return emitter;
            }
        };
        logger = (Logger) LoggerFactory.getLogger(AiChatServiceImpl.class);
        logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        logger.setLevel(Level.DEBUG);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(logs);
    }

    private AiChatRetriever retriever() {
        return new AiChatRetriever(openAi, embeddings, videos, hls);
    }

    private AiChatToolbox toolbox() {
        return new AiChatToolbox(tools, helpTool);
    }

    private AiChatUsageRecorder recorder() {
        return new AiChatUsageRecorder(quota, meters);
    }

    private static NearestRow row(long id, String title) {
        NearestRow r = mock(NearestRow.class);
        when(r.getVideoId()).thenReturn(id);
        when(r.getTitle()).thenReturn(title);
        when(r.getDescription()).thenReturn("x".repeat(500));
        when(r.getSummary()).thenReturn("y".repeat(500));
        return r;
    }

    private static VideoSource video(long id, VideoStatus status, VideoVisibility visibility) {
        return VideoSource.builder().id(id).sourceId("src" + id).title("T" + id).status(status)
                .visibility(visibility).build();
    }

    private static AiChatRequest request(String message) {
        AiChatRequest r = new AiChatRequest();
        r.setMessage(message);
        return r;
    }

    private static AiChatRequest.Turn turn(String role, String content) {
        AiChatRequest.Turn t = new AiChatRequest.Turn();
        t.setRole(role);
        t.setContent(content);
        return t;
    }

    /** Model answer delivered as the given chunks; usage 100 in / 20 out. */
    private void model(String... chunks) {
        when(openAi.streamChat(anyString(), anyList(), anyInt(), any(), any())).thenAnswer(inv -> {
            Consumer<String> onDelta = inv.getArgument(3);
            for (String c : chunks) {
                onDelta.accept(c);
            }
            return new ChatResult(100, 20, "stop", false, List.of());
        });
    }

    private static String frame(SseEmitter.SseEventBuilder builder) {
        StringBuilder sb = new StringBuilder();
        for (ResponseBodyEmitter.DataWithMediaType part : builder.build()) {
            sb.append(part.getData());
        }
        return sb.toString();
    }

    private List<String> frames() throws IOException {
        ArgumentCaptor<SseEmitter.SseEventBuilder> cap = ArgumentCaptor.forClass(SseEmitter.SseEventBuilder.class);
        verify(emitter, org.mockito.Mockito.atLeast(0)).send(cap.capture());
        return cap.getAllValues().stream().map(AiChatServiceImplTest::frame).toList();
    }

    private List<String> eventNames() throws IOException {
        return frames().stream().map(f -> {
            Matcher m = EVENT.matcher(f);
            return m.find() ? m.group(1) : "?";
        }).toList();
    }

    private String allText() throws IOException {
        return String.join("", frames());
    }

    private void releasedAndEnded() {
        verify(quota).unlock(USER_ID);
        verify(quota).streamEnded();
        verify(emitter).complete();
    }

    @Test
    void happyPath_deltaVideosDone_inOrder() throws Exception {
        model("Hello ", "cats\n", "<<VIDEOS>>[1]");

        SseEmitter result = service.stream(user, request("cats please"));

        assertThat(result).isSameAs(emitter);
        assertThat(eventNames()).containsExactly("delta", "delta", "videos", "done");
        String text = allText();
        assertThat(text).contains("\"text\":\"Hello \"").contains("\"id\":1").contains("\"remaining\":17")
                .contains("2026-12-10T00:00:00+07:00").doesNotContain("<<VIDEOS>>");
        verify(quota).tryStartStream();
        verify(quota).recordEmbedding(USER_ID, 11);
        verify(quota).record(USER_ID, true, 100, 20);
        releasedAndEnded();
        assertThat(meters.get("ai.chat.requests").tag("outcome", "ok").counter().count()).isEqualTo(1.0);
        assertThat(meters.get("ai.chat.first_token").timer().count()).isEqualTo(1);
        assertThat(meters.get("ai.chat.total").timer().count()).isEqualTo(1);
    }

    @Test
    void markerSplitAcrossChunks_neverLeaks() throws Exception {
        model("Answer <", "<VID", "EOS", ">>[2]");

        service.stream(user, request("q"));

        String text = allText();
        assertThat(text).doesNotContain("<<").doesNotContain("VID").doesNotContain("[2]");
        assertThat(text).contains("\"id\":2");
    }

    @Test
    void partialMarkerLikeTextWithoutMarker_isFlushedAtEnd() throws Exception {
        model("a <<VID");

        service.stream(user, request("q"));

        assertThat(allText()).contains("\"text\":\"a \"").contains("\"text\":\"<<VID\"");
        assertThat(logs.list).anyMatch(e -> e.getLevel() == Level.WARN && e.getFormattedMessage().contains("AI_CHAT bad-ids"));
    }

    @Test
    void unknownDuplicateAndExtraIds_dropped_atMostFive() throws Exception {
        List<NearestRow> many = new ArrayList<>();
        for (long i = 1; i <= 8; i++) {
            many.add(row(i, "V" + i));
        }
        when(embeddings.nearest(anyString(), anyString(), anyInt())).thenReturn(many);
        model("ok\n<<VIDEOS>>[99,3,3,1,2,4,5,6,7,8]");

        service.stream(user, request("q"));

        String videosFrame = frames().stream().filter(f -> f.contains("event:videos")).findFirst().orElseThrow();
        List<Long> ids = new ArrayList<>();
        Matcher m = Pattern.compile("\"id\":(\\d+)").matcher(videosFrame);
        while (m.find()) {
            ids.add(Long.parseLong(m.group(1)));
        }
        assertThat(ids).containsExactly(3L, 1L, 2L, 4L, 5L);
    }

    @Test
    void hiddenOrUnpublishedVideo_droppedAtRecheck() throws Exception {
        org.mockito.Mockito.doReturn(List.of(
                video(1, VideoStatus.PUBLISHED, VideoVisibility.HIDDEN),
                video(2, VideoStatus.PENDING, VideoVisibility.FEED),
                video(3, VideoStatus.PUBLISHED, VideoVisibility.FEED))).when(videos).findAllById(any());
        model("x\n<<VIDEOS>>[1,2,3]");

        service.stream(user, request("q"));

        String videosFrame = frames().stream().filter(f -> f.contains("event:videos")).findFirst().orElseThrow();
        assertThat(videosFrame).contains("\"id\":3").doesNotContain("\"id\":1,").doesNotContain("\"id\":2,");
    }

    @Test
    void markerOnlyAnswer_stillCountsAsMessage() throws Exception {
        model("<<VIDEOS>>[1]");

        service.stream(user, request("q"));

        assertThat(eventNames()).containsExactly("videos", "done");
        verify(quota).record(eq(USER_ID), eq(true), anyLong(), anyLong());
    }

    @Test
    void textAfterIdList_isIgnored_andCardsStillReturned() throws Exception {
        model("answer\n<<VIDEOS>>[1, 2]\nNguồn: Funny App");

        service.stream(user, request("q"));

        assertThat(allText()).contains("\"id\":1").contains("\"id\":2").doesNotContain("Nguồn");
        assertThat(logs.list).noneMatch(e -> e.getFormattedMessage().contains("AI_CHAT bad-ids"));
    }

    @Test
    void brokenOrMissingMarker_noCardsAndWarn() throws Exception {
        model("answer\n<<VIDEOS>>[1,abc");

        service.stream(user, request("q"));

        assertThat(eventNames()).containsExactly("delta", "videos", "done");
        assertThat(allText()).contains("\"items\":[]");
        assertThat(logs.list).anyMatch(e -> e.getLevel() == Level.WARN && e.getFormattedMessage().contains("AI_CHAT bad-ids"));
        verify(videos, never()).findAllById(any());
    }

    @Test
    void emptyIdList_noCardsAndNoWarn() throws Exception {
        model("nothing fits\n<<VIDEOS>>[]");

        service.stream(user, request("q"));

        assertThat(allText()).contains("\"items\":[]");
        assertThat(logs.list).noneMatch(e -> e.getLevel() == Level.WARN);
    }

    @Test
    void embedsLastTwoUserMessages_andPromptKeepsUserTextOutOfSystem() throws Exception {
        AiChatRequest r = request("third");
        r.setHistory(List.of(turn("user", "first"), turn("assistant", "reply"), turn("user", "second")));
        model("ok\n<<VIDEOS>>[]");

        service.stream(user, r);

        verify(openAi).embed(eq("text-embedding-3-small"), eq("second\nthird"));
        ArgumentCaptor<List<OpenAiClient.ChatMessage>> cap = ArgumentCaptor.forClass(List.class);
        verify(openAi).streamChat(anyString(), cap.capture(), anyInt(), any(), any());
        List<OpenAiClient.ChatMessage> msgs = cap.getValue();
        assertThat(msgs.get(0).content()).isEqualTo(AiChatPrompt.SYSTEM).doesNotContain("third");
        assertThat(msgs.get(1).role()).isEqualTo("system");
        assertThat(msgs.get(1).content()).contains("id: 1").contains("title: Cats").doesNotContain("x".repeat(301))
                .contains("thumbnail: " + "y".repeat(300)).doesNotContain("y".repeat(301));
        assertThat(msgs.stream().skip(2).map(OpenAiClient.ChatMessage::role))
                .containsExactly("user", "assistant", "user", "user");
        assertThat(msgs.stream().filter(m -> "system".equals(m.role())).map(OpenAiClient.ChatMessage::content))
                .noneMatch(c -> c.contains("third") || c.contains("second"));
    }

    @Test
    void validation_rejectsBadInput_withoutTouchingQuota() {
        AiChatRequest tooManyTurns = request("q");
        tooManyTurns.setHistory(java.util.Collections.nCopies(7, turn("user", "a")));
        AiChatRequest badRole = request("q");
        badRole.setHistory(List.of(turn("system", "a")));
        AiChatRequest longTurn = request("q");
        longTurn.setHistory(List.of(turn("user", "a".repeat(2001))));
        AiChatRequest nullTurn = request("q");
        nullTurn.setHistory(java.util.Arrays.asList((AiChatRequest.Turn) null));
        AiChatRequest nullContent = request("q");
        nullContent.setHistory(List.of(turn("user", null)));

        for (AiChatRequest bad : new AiChatRequest[]{null, request(null), request("   "), request("a".repeat(2001)),
                tooManyTurns, badRole, longTurn, nullTurn, nullContent}) {
            CustomException e = (CustomException) catchThrowable(() -> service.stream(user, bad));
            assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(e.getMessageKey()).isEqualTo("error.aiChat.messageInvalid");
        }
        verify(quota, never()).checkCanStart(any());
        verify(quota, never()).tryStartStream();
    }

    @Test
    void validation_acceptsBoundaryValues() {
        AiChatRequest ok = request("a".repeat(2000));
        ok.setHistory(java.util.Collections.nCopies(6, turn("assistant", "a".repeat(2000))));
        model("x\n<<VIDEOS>>[]");

        service.stream(user, ok);

        verify(quota).checkCanStart(user);
    }

    @Test
    void busy_returns409_andStartsNothing() {
        when(quota.tryLock(USER_ID)).thenReturn(false);

        CustomException e = (CustomException) catchThrowable(() -> service.stream(user, request("q")));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(e.getMessageKey()).isEqualTo("error.aiChat.busy");
        verify(quota, never()).tryStartStream();
        verify(quota, never()).unlock(anyLong());
    }

    @Test
    void streamSlotTakenByRace_returns503_releasesLock_andStartsNothing() {
        when(quota.tryStartStream()).thenReturn(false);

        CustomException e = (CustomException) catchThrowable(() -> service.stream(user, request("q")));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(e.getMessageKey()).isEqualTo("error.aiChat.disabled");
        verify(quota).unlock(USER_ID);
        verify(quota, never()).streamEnded();
        verify(openAi, never()).embed(anyString(), anyString());
    }

    @Test
    void quotaRefusal_passesThrough_withoutLock() {
        doThrow(CustomException.of(HttpStatus.TOO_MANY_REQUESTS, 429, "error.aiChat.dailyLimit", "x"))
                .when(quota).checkCanStart(user);

        CustomException e = (CustomException) catchThrowable(() -> service.stream(user, request("q")));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        verify(quota, never()).tryLock(anyLong());
        verify(quota, never()).tryStartStream();
    }

    @Test
    void upstreamBeforeFirstDelta_errorEvent_notCounted() throws Exception {
        when(openAi.streamChat(anyString(), anyList(), anyInt(), any(), any()))
                .thenThrow(new OpenAiUpstreamException(503, "openai.http.503"));

        service.stream(user, request("q"));

        assertThat(eventNames()).containsExactly("error");
        assertThat(allText()).contains("error.aiChat.upstream");
        verify(quota, never()).record(anyLong(), org.mockito.ArgumentMatchers.anyBoolean(), anyLong(), anyLong());
        verify(quota).recordEmbedding(USER_ID, 11);
        releasedAndEnded();
        assertThat(meters.get("ai.chat.requests").tag("outcome", "upstream_error").counter().count()).isEqualTo(1.0);
    }

    @Test
    void timeoutBeforeFirstDelta_timeoutCode() throws Exception {
        when(openAi.streamChat(anyString(), anyList(), anyInt(), any(), any()))
                .thenThrow(new OpenAiTimeoutException("openai.timeout"));

        service.stream(user, request("q"));

        assertThat(allText()).contains("error.aiChat.timeout");
        verify(quota, never()).record(anyLong(), org.mockito.ArgumentMatchers.anyBoolean(), anyLong(), anyLong());
        releasedAndEnded();
    }

    @Test
    void embeddingFailure_isUpstreamError() throws Exception {
        when(openAi.embed(anyString(), anyString())).thenThrow(new OpenAiUpstreamException(429, "openai.http.429"));

        service.stream(user, request("q"));

        assertThat(eventNames()).containsExactly("error");
        verify(openAi, never()).streamChat(anyString(), anyList(), anyInt(), any(), any());
        releasedAndEnded();
    }

    @Test
    void errorAfterFirstDelta_errorEvent_andCounted() throws Exception {
        when(openAi.streamChat(anyString(), anyList(), anyInt(), any(), any())).thenAnswer(inv -> {
            Consumer<String> onDelta = inv.getArgument(3);
            onDelta.accept("partial answer");
            throw new OpenAiUpstreamException(0, "openai.io");
        });

        service.stream(user, request("q"));

        assertThat(eventNames()).containsExactly("delta", "error");
        verify(quota).record(USER_ID, true, 0, 0);
        releasedAndEnded();
    }

    @Test
    void clientAbort_cancelsUpstream_releasesEverything_andCountsAfterFirstDelta() throws Exception {
        doThrow(new IOException("broken pipe")).when(emitter).send(any(SseEmitter.SseEventBuilder.class));
        StreamControl[] seen = new StreamControl[1];
        when(openAi.streamChat(anyString(), anyList(), anyInt(), any(), any())).thenAnswer(inv -> {
            seen[0] = inv.getArgument(4);
            Consumer<String> onDelta = inv.getArgument(3);
            onDelta.accept("hello");
            return new ChatResult(0, 0, null, seen[0].isCancelled(), List.of());
        });

        service.stream(user, request("q"));

        assertThat(seen[0].isCancelled()).isTrue();
        verify(quota, never()).snapshot(any());
        releasedAndEnded();
        assertThat(meters.get("ai.chat.requests").tag("outcome", "aborted").counter().count()).isEqualTo(1.0);
    }

    @Test
    void abortAfterFirstDelta_withUsage_isCounted() throws Exception {
        when(openAi.streamChat(anyString(), anyList(), anyInt(), any(), any())).thenAnswer(inv -> {
            Consumer<String> onDelta = inv.getArgument(3);
            onDelta.accept("hello");
            return new ChatResult(50, 5, null, true, List.of());
        });

        service.stream(user, request("q"));

        verify(quota).record(USER_ID, true, 50, 5);
        assertThat(eventNames()).containsExactly("delta");
        releasedAndEnded();
    }

    @Test
    void emitterCallbacks_cancelTheUpstreamControl() throws Exception {
        List<StreamControl> controls = new ArrayList<>();
        when(openAi.streamChat(anyString(), anyList(), anyInt(), any(), any())).thenAnswer(inv -> {
            controls.add(inv.getArgument(4));
            return new ChatResult(0, 0, "stop", false, List.of());
        });

        service.stream(user, request("q"));

        ArgumentCaptor<Runnable> completion = ArgumentCaptor.forClass(Runnable.class);
        ArgumentCaptor<Runnable> timeout = ArgumentCaptor.forClass(Runnable.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Consumer<Throwable>> error = ArgumentCaptor.forClass(Consumer.class);
        verify(emitter).onCompletion(completion.capture());
        verify(emitter).onTimeout(timeout.capture());
        verify(emitter).onError(error.capture());
        assertThat(controls.get(0).isCancelled()).isFalse();
        completion.getValue().run();
        assertThat(controls.get(0).isCancelled()).isTrue();
        // the other callbacks are wired to the same cancel
        timeout.getValue().run();
        error.getValue().accept(new IOException("x"));
    }

    @Test
    void logs_haveNoMessageText_andCarryMetrics() throws Exception {
        String secret = "my-very-secret-question";
        model("answer text here\n<<VIDEOS>>[1]");

        service.stream(user, request(secret));

        String joined = logs.list.stream().map(ILoggingEvent::getFormattedMessage).reduce("", String::concat);
        assertThat(joined).doesNotContain(secret).doesNotContain("answer text here");
        assertThat(logs.list).anyMatch(e -> e.getLevel() == Level.INFO
                && e.getFormattedMessage().startsWith("AI_CHAT message user=7 candidates=3 suggested=1 inTok=100 outTok=20 rounds=1 firstTokenMs="));
    }

    @Test
    void executorRejection_releasesLockAndStream() {
        aiChatProps = new AiChatProperties();
        AiChatServiceImpl rejecting = new AiChatServiceImpl(quota, openAi, retriever(), toolbox(), recorder(), aiChatProps,
                JsonMapper.builder().build(), r -> {
            throw new java.util.concurrent.RejectedExecutionException("full");
        }) {
            @Override
            SseEmitter newEmitter(long timeoutMs) {
                return emitter;
            }
        };

        Throwable t = catchThrowable(() -> rejecting.stream(user, request("q")));

        assertThat(t).isInstanceOf(java.util.concurrent.RejectedExecutionException.class);
        verify(quota).streamEnded();
        verify(quota).unlock(USER_ID);
    }

    @Test
    void defaultEmitter_hasTimeoutBeyondTotalTimeout() {
        AiChatServiceImpl plain = new AiChatServiceImpl(quota, openAi, retriever(), toolbox(), recorder(), new AiChatProperties(),
                JsonMapper.builder().build(), r -> { });

        SseEmitter e = plain.newEmitter(75_000L);

        assertThat(e.getTimeout()).isEqualTo(75_000L);
        assertThat(Optional.of(e)).isPresent();
    }

    // ---- admin analytics tool loop (AA-3) ----

    private final UserDetailDto admin = UserDetailDto.builder().id(USER_ID).email("a@x.com").role("ADMIN").build();

    private static List<ToolCall> calls(int n) {
        List<ToolCall> l = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            l.add(new ToolCall("c" + i, "revenue", "{}"));
        }
        return l;
    }

    /** Scripted rounds: each entry is (text, toolCalls); toolChoice and message lists are captured per round. */
    private List<String> choices = new ArrayList<>();
    private List<List<ChatMessage>> sent = new ArrayList<>();
    private List<List<java.util.Map<String, Object>>> toolsSent = new ArrayList<>();

    @SuppressWarnings("unchecked")
    private void rounds(Object[]... script) {
        int[] i = {0};
        when(openAi.streamChat(anyString(), anyList(), anyInt(), any(), any(), any(), any())).thenAnswer(inv -> {
            Object[] r = script[Math.min(i[0]++, script.length - 1)];
            sent.add(new ArrayList<>((List<ChatMessage>) inv.getArgument(1)));
            toolsSent.add(inv.getArgument(3));
            choices.add(inv.getArgument(4));
            Consumer<String> onDelta = inv.getArgument(5);
            if (r[0] != null) {
                onDelta.accept((String) r[0]);
            }
            return new ChatResult(100, 20, "stop", false, (List<ToolCall>) r[1]);
        });
    }

    @Test
    void admin_oneToolRound_runsToolAndAnswers() throws Exception {
        when(tools.run(any(), anyString(), anyString())).thenReturn("{\"total\":5}");
        rounds(new Object[]{null, calls(1)}, new Object[]{"Total 5\n<<VIDEOS>>[]", List.of()});

        service.stream(admin, request("revenue?"));

        verify(tools).run(admin, "revenue", "{}");
        assertThat(eventNames()).containsExactly("status", "delta", "videos", "done");
        assertThat(allText()).contains("\"tool\":\"revenue\"");
        assertThat(choices).containsExactly("auto", "auto");
        assertThat(toolsSent.get(0)).isNotEmpty();
        List<ChatMessage> second = sent.get(1);
        assertThat(second.get(second.size() - 2).toolCalls()).hasSize(1);
        assertThat(second.get(second.size() - 1).role()).isEqualTo("tool");
        assertThat(second.get(second.size() - 1).content()).isEqualTo("{\"total\":5}");
        assertThat(sent.get(0).get(2).content()).contains("Today is ").contains("read-only aggregates")
                .contains("call recent_videos")
                .contains("always name the metric in the answer")
                .contains("never call viewers \"l\u01b0\u1ee3t xem\"")
                .contains("period starts before 2027-01-02");
        verify(quota).record(USER_ID, true, 200, 40);
        releasedAndEnded();
    }

    @Test
    void admin_modelKeepsCalling_capsAtFourCallsAndThreeRounds() throws Exception {
        when(tools.run(any(), anyString(), anyString())).thenReturn("{}");
        rounds(new Object[]{null, calls(3)}, new Object[]{null, calls(3)}, new Object[]{"done\n<<VIDEOS>>[]", calls(3)});

        service.stream(admin, request("q"));

        verify(tools, org.mockito.Mockito.times(4)).run(any(), anyString(), anyString());
        assertThat(choices).containsExactly("auto", "auto", "none");
        assertThat(sent).hasSize(3);
        List<ChatMessage> third = sent.get(2);
        assertThat(third.stream().filter(m -> "tool".equals(m.role())).map(ChatMessage::content).toList())
                .containsExactly("{}", "{}", "{}", "{}", "{\"error\":\"limit_reached\"}", "{\"error\":\"limit_reached\"}");
        assertThat(eventNames()).contains("done");
    }

    @Test
    void admin_callCapReachedEarly_nextRoundIsNone() {
        when(tools.run(any(), anyString(), anyString())).thenReturn("{}");
        rounds(new Object[]{null, calls(4)}, new Object[]{"x\n<<VIDEOS>>[]", List.of()});

        service.stream(admin, request("q"));

        assertThat(choices).containsExactly("auto", "none");
    }

    @Test
    void nonAdmin_sendsNoTools_andForgedToolCallRunsNothing() {
        when(openAi.streamChat(anyString(), anyList(), anyInt(), any(), any()))
                .thenReturn(new ChatResult(10, 2, "tool_calls", false, calls(2)));

        service.stream(user, request("q"));

        verify(openAi, never()).streamChat(anyString(), anyList(), anyInt(), any(), any(), any(), any());
        verify(tools, never()).run(any(), anyString(), anyString());
        assertThat(logs.list).anyMatch(e -> e.getLevel() == Level.WARN
                && e.getFormattedMessage().contains("ai.analytics tool call dropped"));
        verify(quota).unlock(USER_ID);
    }

    @Test
    void killSwitchOff_adminGetsNoTools() {
        aiChatProps.setAnalyticsEnabled(false);
        model("hi\n<<VIDEOS>>[]");

        service.stream(admin, request("q"));

        verify(openAi, never()).streamChat(anyString(), anyList(), anyInt(), any(), any(), any(), any());
        verify(tools, never()).run(any(), anyString(), anyString());
    }

    @Test
    void admin_abortBetweenRounds_stopsLoopAndReleases() {
        StreamControl[] holder = new StreamControl[1];
        when(tools.run(any(), anyString(), anyString())).thenAnswer(inv -> {
            holder[0].cancel();
            return "{}";
        });
        when(openAi.streamChat(anyString(), anyList(), anyInt(), any(), any(), any(), any())).thenAnswer(inv -> {
            holder[0] = inv.getArgument(6);
            return new ChatResult(100, 20, "tool_calls", false, calls(1));
        });

        service.stream(admin, request("q"));

        verify(openAi, org.mockito.Mockito.times(1)).streamChat(anyString(), anyList(), anyInt(), any(), any(), any(), any());
        assertThat(meters.get("ai.chat.requests").tag("outcome", "aborted").counter().count()).isEqualTo(1.0);
        verify(quota).unlock(USER_ID);
        verify(quota).streamEnded();
    }

    @Test
    void admin_videoOnlyAnswer_stillReturnsCards() throws Exception {
        rounds(new Object[]{"Here\n<<VIDEOS>>[1,2]", List.of()});

        service.stream(admin, request("cats"));

        verify(tools, never()).run(any(), anyString(), anyString());
        assertThat(eventNames()).containsExactly("delta", "videos", "done");
        assertThat(allText()).contains("\"id\":1").contains("\"id\":2");
    }

    // ---- search_help for all chat users (HD-5) ----

    private static List<Object> toolNames(List<java.util.Map<String, Object>> tools) {
        return tools.stream().map(t -> ((java.util.Map<?, ?>) t.get("function")).get("name")).collect(
                java.util.stream.Collectors.toList());
    }

    @Test
    void help_nonAdminGetsOnlySearchHelp_andResultGoesBackAsToolMessage() {
        aiChatProps.setHelpEnabled(true);
        when(helpTool.run(any(), anyString(), any())).thenReturn("{\"results\":[]}");
        rounds(new Object[]{null, List.of(new ToolCall("h1", "search_help", "{\"query\":\"q\"}"))},
                new Object[]{"chưa có trong tài liệu\n<<VIDEOS>>[]", List.of()});

        service.stream(user, request("how?"));

        assertThat(toolNames(toolsSent.get(0))).containsExactly("search_help");
        verify(helpTool).run(eq(user), eq("{\"query\":\"q\"}"), any());
        List<ChatMessage> second = sent.get(1);
        assertThat(second.get(second.size() - 1).role()).isEqualTo("tool");
        assertThat(second.get(second.size() - 1).content()).isEqualTo("{\"results\":[]}");
        assertThat(sent.get(0).stream().map(ChatMessage::content)).anyMatch(c -> c != null && c.contains("search_help"));
        verify(tools, never()).run(any(), anyString(), anyString());
    }

    @Test
    void help_afterSearchHelp_nextRoundGetsCompactCandidateBlock() throws Exception {
        aiChatProps.setHelpEnabled(true);
        when(helpTool.run(any(), anyString(), any())).thenReturn("{\"results\":[]}");
        rounds(new Object[]{null, List.of(new ToolCall("h1", "search_help", "{\"query\":\"q\"}"))},
                new Object[]{"Here\n<<VIDEOS>>[1]", List.of()});

        service.stream(user, request("how?"));

        String first = sent.get(0).get(AiChatPrompt.CANDIDATE_INDEX).content();
        String second = sent.get(1).get(AiChatPrompt.CANDIDATE_INDEX).content();
        assertThat(first).contains("id: 1").contains("description: ");
        assertThat(second).contains("CANDIDATE VIDEOS").contains("id: 1").contains("title: ")
                .doesNotContain("description: ").doesNotContain("thumbnail: ");
        assertThat(second.length()).isLessThan(first.length());
        assertThat(allText()).contains("\"id\":1");
    }

    @Test
    void analyticsToolRound_keepsFullCandidateBlock() {
        when(tools.run(any(), anyString(), anyString())).thenReturn("{}");
        rounds(new Object[]{null, calls(1)}, new Object[]{"x\n<<VIDEOS>>[]", List.of()});

        service.stream(admin, request("q"));

        assertThat(sent.get(1).get(AiChatPrompt.CANDIDATE_INDEX).content()).contains("description: ");
    }

    @Test
    void help_adminGetsSearchHelpPlusElevenAnalyticsTools() {
        aiChatProps.setHelpEnabled(true);
        rounds(new Object[]{"hi\n<<VIDEOS>>[]", List.of()});

        service.stream(admin, request("q"));

        assertThat(toolsSent.get(0)).hasSize(12);
        assertThat(toolNames(toolsSent.get(0))).contains("search_help", "revenue");
    }

    @Test
    void help_adminWithAnalyticsOff_stillGetsSearchHelp() {
        aiChatProps.setHelpEnabled(true);
        aiChatProps.setAnalyticsEnabled(false);
        rounds(new Object[]{"hi\n<<VIDEOS>>[]", List.of()});

        service.stream(admin, request("q"));

        assertThat(toolNames(toolsSent.get(0))).containsExactly("search_help");
    }

    @Test
    void help_disabled_nonAdminUsesOldPathWithoutTools() {
        model("hi\n<<VIDEOS>>[]");

        service.stream(user, request("q"));

        verify(openAi, never()).streamChat(anyString(), anyList(), anyInt(), any(), any(), any(), any());
        verify(openAi).streamChat(anyString(), anyList(), anyInt(), any(), any());
    }

    @Test
    void help_disabled_adminLacksSearchHelp() {
        rounds(new Object[]{"hi\n<<VIDEOS>>[]", List.of()});

        service.stream(admin, request("q"));

        assertThat(toolsSent.get(0)).hasSize(11);
        assertThat(toolNames(toolsSent.get(0))).doesNotContain("search_help");
    }

    @Test
    void help_nonAdminCallingAnalyticsToolRunsNothing() {
        aiChatProps.setHelpEnabled(true);
        rounds(new Object[]{null, calls(1)}, new Object[]{"x\n<<VIDEOS>>[]", List.of()});

        service.stream(user, request("q"));

        verify(tools, never()).run(any(), anyString(), anyString());
        verify(helpTool, never()).run(any(), anyString(), any());
        List<ChatMessage> second = sent.get(1);
        assertThat(second.get(second.size() - 1).content()).isEqualTo("{\"error\":\"forbidden\"}");
    }
}
