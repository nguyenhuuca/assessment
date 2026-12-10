package com.canhlabs.funnyapp.client;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.canhlabs.funnyapp.exception.OpenAiTimeoutException;
import com.canhlabs.funnyapp.exception.OpenAiUpstreamException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenAiClientTest {

    private static final String KEY = "sk-test-secret-key";
    private static final List<OpenAiClient.ChatMessage> MSGS =
            List.of(new OpenAiClient.ChatMessage("user", "super secret question"));

    private HttpServer server;
    private String base;
    private final AtomicReference<String> auth = new AtomicReference<>();
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private final CountDownLatch release = new CountDownLatch(1);
    private final JsonMapper mapper = JsonMapper.builder().build();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    @AfterEach
    void stop() {
        release.countDown();
        server.stop(0);
    }

    private OpenAiClient client(Duration firstToken, Duration total) {
        return new OpenAiClient(HttpClient.newHttpClient(), mapper, KEY, base + "/", firstToken, total);
    }

    private OpenAiClient client() {
        return client(Duration.ofSeconds(5), Duration.ofSeconds(10));
    }

    private void json(String path, int status, String body) {
        server.createContext(path, ex -> {
            record(ex);
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(bytes);
            }
        });
    }

    private void record(HttpExchange ex) throws IOException {
        auth.set(ex.getRequestHeaders().getFirst("Authorization"));
        requestBody.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
    }

    private static void sse(OutputStream os, String data) throws IOException {
        os.write(("data: " + data + "\n\n").getBytes(StandardCharsets.UTF_8));
        os.flush();
    }

    private static String delta(String text) {
        return "{\"choices\":[{\"delta\":{\"content\":\"" + text + "\"},\"finish_reason\":null}]}";
    }

    @Test
    void embed_parsesVectorAndUsage_andSendsBearerKey() {
        json("/v1/embeddings", 200,
                "{\"data\":[{\"embedding\":[0.5,-1.0,2.25]}],\"usage\":{\"prompt_tokens\":7}}");

        OpenAiClient.EmbeddingResult r = client().embed("text-embedding-3-small", "hello");

        assertThat(r.vector()).containsExactly(0.5f, -1.0f, 2.25f);
        assertThat(r.promptTokens()).isEqualTo(7);
        assertThat(auth.get()).isEqualTo("Bearer " + KEY);
        assertThat(requestBody.get()).contains("\"model\":\"text-embedding-3-small\"").contains("\"input\":\"hello\"");
    }

    @Test
    void describeImage_sendsImagePartWithLowDetail_andParsesTextAndUsage() {
        json("/v1/chat/completions", 200,
                "{\"choices\":[{\"message\":{\"content\":\"  Núi sương  \"}}],"
                        + "\"usage\":{\"prompt_tokens\":120,\"completion_tokens\":30}}");

        OpenAiClient.VisionResult r = client().describeImage("gpt-4o-mini", "sys", "Title: X",
                "data:image/jpeg;base64,AAAA", 220);

        assertThat(r).isEqualTo(new OpenAiClient.VisionResult("Núi sương", 120, 30));
        assertThat(auth.get()).isEqualTo("Bearer " + KEY);
        assertThat(requestBody.get())
                .contains("\"type\":\"image_url\"")
                .contains("\"url\":\"data:image/jpeg;base64,AAAA\"")
                .contains("\"detail\":\"low\"")
                .contains("\"max_tokens\":220")
                .doesNotContain("\"stream\"");
    }

    @Test
    void describeImage_upstreamStatus_isUpstreamException() {
        json("/v1/chat/completions", 400, "{}");

        assertThatThrownBy(() -> client().describeImage("m", "s", "u", "data:x", 10))
                .isInstanceOfSatisfying(OpenAiUpstreamException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
    }

    @Test
    void describeImage_emptyText_isUpstreamException() {
        json("/v1/chat/completions", 200, "{\"choices\":[{\"message\":{\"content\":\" \"}}]}");

        assertThatThrownBy(() -> client().describeImage("m", "s", "u", "data:x", 10))
                .isInstanceOf(OpenAiUpstreamException.class);
    }

    @Test
    void describeImage_connectionError_isUpstreamWithStatusZero() {
        server.stop(0);

        assertThatThrownBy(() -> client().describeImage("m", "s", "u", "data:x", 10))
                .isInstanceOfSatisfying(OpenAiUpstreamException.class, e -> assertThat(e.getStatus()).isZero());
    }

    @Test
    void describeImage_slowServer_timesOut() {
        server.createContext("/v1/chat/completions", ex -> {
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            ex.close();
        });

        assertThatThrownBy(() -> client(Duration.ofSeconds(5), Duration.ofMillis(300))
                .describeImage("m", "s", "u", "data:x", 10)).isInstanceOf(OpenAiTimeoutException.class);
    }

    @Test
    void embed_upstreamStatus_isUpstreamException() {
        json("/v1/embeddings", 429, "{}");

        assertThatThrownBy(() -> client().embed("m", "x"))
                .isInstanceOfSatisfying(OpenAiUpstreamException.class, e -> assertThat(e.getStatus()).isEqualTo(429));
    }

    @Test
    void embed_emptyData_isUpstreamException() {
        json("/v1/embeddings", 200, "{\"data\":[]}");

        assertThatThrownBy(() -> client().embed("m", "x")).isInstanceOf(OpenAiUpstreamException.class);
    }

    @Test
    void embed_connectionError_isUpstreamWithStatusZero() {
        server.stop(0);

        assertThatThrownBy(() -> client().embed("m", "x"))
                .isInstanceOfSatisfying(OpenAiUpstreamException.class, e -> assertThat(e.getStatus()).isZero());
    }

    @Test
    void embed_slowServer_timesOut() {
        server.createContext("/v1/embeddings", ex -> {
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            ex.close();
        });

        assertThatThrownBy(() -> client(Duration.ofSeconds(1), Duration.ofMillis(300)).embed("m", "x"))
                .isInstanceOf(OpenAiTimeoutException.class);
    }

    @Test
    void streamChat_deltasInOrder_usageAndDone() {
        server.createContext("/v1/chat/completions", ex -> {
            record(ex);
            ex.getResponseHeaders().add("Content-Type", "text/event-stream");
            ex.sendResponseHeaders(200, 0);
            try (OutputStream os = ex.getResponseBody()) {
                sse(os, "{\"choices\":[{\"delta\":{\"role\":\"assistant\"}}]}");
                sse(os, delta("Hel"));
                sse(os, delta("lo"));
                sse(os, "{\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}");
                sse(os, "{\"choices\":[],\"usage\":{\"prompt_tokens\":11,\"completion_tokens\":3}}");
                sse(os, "[DONE]");
            }
        });
        List<String> got = new ArrayList<>();

        OpenAiClient.ChatResult r = client().streamChat("gpt-x", MSGS, 100, got::add, new OpenAiClient.StreamControl());

        assertThat(got).containsExactly("Hel", "lo");
        assertThat(r.promptTokens()).isEqualTo(11);
        assertThat(r.completionTokens()).isEqualTo(3);
        assertThat(r.finishReason()).isEqualTo("stop");
        assertThat(r.cancelled()).isFalse();
        assertThat(auth.get()).isEqualTo("Bearer " + KEY);
        assertThat(requestBody.get()).contains("\"stream\":true").contains("\"include_usage\":true")
                .contains("\"max_tokens\":100").contains("\"model\":\"gpt-x\"");
    }

    @Test
    void streamChat_status500_isUpstream() {
        json("/v1/chat/completions", 500, "{}");

        assertThatThrownBy(() -> client().streamChat("m", MSGS, 10, d -> { }, new OpenAiClient.StreamControl()))
                .isInstanceOfSatisfying(OpenAiUpstreamException.class, e -> assertThat(e.getStatus()).isEqualTo(500));
    }

    @Test
    void streamChat_status429_isUpstream() {
        json("/v1/chat/completions", 429, "{}");

        assertThatThrownBy(() -> client().streamChat("m", MSGS, 10, d -> { }, new OpenAiClient.StreamControl()))
                .isInstanceOfSatisfying(OpenAiUpstreamException.class, e -> assertThat(e.getStatus()).isEqualTo(429));
    }

    @Test
    void streamChat_status400_isUpstream() {
        json("/v1/chat/completions", 400, "{}");

        assertThatThrownBy(() -> client().streamChat("m", MSGS, 10, d -> { }, new OpenAiClient.StreamControl()))
                .isInstanceOfSatisfying(OpenAiUpstreamException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
    }

    @Test
    void streamChat_connectionError_isUpstream() {
        server.stop(0);

        assertThatThrownBy(() -> client().streamChat("m", MSGS, 10, d -> { }, new OpenAiClient.StreamControl()))
                .isInstanceOfSatisfying(OpenAiUpstreamException.class, e -> assertThat(e.getStatus()).isZero());
    }

    @Test
    void streamChat_slowFirstToken_timesOut() {
        server.createContext("/v1/chat/completions", ex -> {
            record(ex);
            ex.sendResponseHeaders(200, 0);
            OutputStream os = ex.getResponseBody();
            os.flush();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            ex.close();
        });
        List<String> got = new ArrayList<>();
        long t0 = System.nanoTime();

        assertThatThrownBy(() -> client(Duration.ofMillis(400), Duration.ofSeconds(30))
                .streamChat("m", MSGS, 10, got::add, new OpenAiClient.StreamControl()))
                .isInstanceOf(OpenAiTimeoutException.class);

        assertThat(got).isEmpty();
        assertThat(Duration.ofNanos(System.nanoTime() - t0)).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void streamChat_totalTimeoutAfterFirstToken_timesOut() {
        server.createContext("/v1/chat/completions", ex -> {
            record(ex);
            ex.sendResponseHeaders(200, 0);
            OutputStream os = ex.getResponseBody();
            sse(os, delta("a"));
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            ex.close();
        });
        List<String> got = new ArrayList<>();

        assertThatThrownBy(() -> client(Duration.ofSeconds(5), Duration.ofMillis(700))
                .streamChat("m", MSGS, 10, got::add, new OpenAiClient.StreamControl()))
                .isInstanceOf(OpenAiTimeoutException.class);

        assertThat(got).containsExactly("a");
    }

    @Test
    void streamChat_cancel_stopsReadingAndReturns() throws Exception {
        server.createContext("/v1/chat/completions", ex -> {
            record(ex);
            ex.sendResponseHeaders(200, 0);
            OutputStream os = ex.getResponseBody();
            try {
                sse(os, delta("a"));
                release.await(10, TimeUnit.SECONDS);
                sse(os, delta("never"));
            } catch (IOException | InterruptedException ignored) {
                // client went away
            }
            ex.close();
        });
        OpenAiClient.StreamControl control = new OpenAiClient.StreamControl();
        List<String> got = new ArrayList<>();
        CountDownLatch first = new CountDownLatch(1);

        Thread canceller = Thread.ofPlatform().start(() -> {
            try {
                first.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            control.cancel();
        });
        OpenAiClient.ChatResult r = client().streamChat("m", MSGS, 10, d -> {
            got.add(d);
            first.countDown();
        }, control);
        canceller.join();

        assertThat(r.cancelled()).isTrue();
        assertThat(got).containsExactly("a");
    }

    @Test
    void streamChat_cancelledBeforeStart_returnsCancelled() {
        server.createContext("/v1/chat/completions", ex -> {
            record(ex);
            ex.sendResponseHeaders(200, 0);
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            ex.close();
        });
        OpenAiClient.StreamControl control = new OpenAiClient.StreamControl();
        control.cancel();

        OpenAiClient.ChatResult r = client().streamChat("m", MSGS, 10, d -> { }, control);

        assertThat(r.cancelled()).isTrue();
    }

    @Test
    void neitherKeyNorMessageContentIsLogged() {
        Logger logger = (Logger) LoggerFactory.getLogger(OpenAiClient.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            json("/v1/chat/completions", 500, "{}");
            json("/v1/embeddings", 429, "{}");
            assertThatThrownBy(() -> client().streamChat("m", MSGS, 10, d -> { }, new OpenAiClient.StreamControl()))
                    .isInstanceOf(OpenAiUpstreamException.class);
            assertThatThrownBy(() -> client().embed("m", "super secret question"))
                    .isInstanceOf(OpenAiUpstreamException.class);

            assertThat(appender.list).isNotEmpty();
            assertThat(appender.list).allSatisfy(e -> assertThat(e.getFormattedMessage())
                    .doesNotContain(KEY).doesNotContain("super secret"));
        } finally {
            logger.detachAppender(appender);
        }
    }

    private void sseServer(String... events) {
        server.createContext("/v1/chat/completions", ex -> {
            record(ex);
            ex.getResponseHeaders().add("Content-Type", "text/event-stream");
            ex.sendResponseHeaders(200, 0);
            try (OutputStream os = ex.getResponseBody()) {
                for (String e : events) {
                    sse(os, e);
                }
            }
        });
    }

    private static String toolDelta(String inner) {
        return "{\"choices\":[{\"delta\":{\"tool_calls\":[" + inner + "]},\"finish_reason\":null}]}";
    }

    private static final String STOP = "{\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}";
    private static final String TOOL_CALLS_END = "{\"choices\":[{\"delta\":{},\"finish_reason\":\"tool_calls\"}]}";

    @Test
    void streamChat_parallelToolCalls_fragmentsJoinedInIndexOrder() {
        sseServer(
                toolDelta("{\"index\":1,\"id\":\"c2\",\"type\":\"function\",\"function\":{\"name\":\"b\",\"arguments\":\"\"}}"),
                toolDelta("{\"index\":0,\"id\":\"c1\",\"type\":\"function\",\"function\":{\"name\":\"a\",\"arguments\":\"{\\\"x\\\":\"}}"),
                toolDelta("{\"index\":1,\"function\":{\"arguments\":\"{\\\"y\\\":2}\"}}"),
                toolDelta("{\"index\":0,\"function\":{\"arguments\":\"1}\"}}"),
                TOOL_CALLS_END,
                "[DONE]");
        List<String> got = new ArrayList<>();

        OpenAiClient.ChatResult r = client().streamChat("m", MSGS, 10, got::add, new OpenAiClient.StreamControl());

        assertThat(got).isEmpty();
        assertThat(r.finishReason()).isEqualTo("tool_calls");
        assertThat(r.toolCalls()).containsExactly(
                new OpenAiClient.ToolCall("c1", "a", "{\"x\":1}"),
                new OpenAiClient.ToolCall("c2", "b", "{\"y\":2}"));
    }

    @Test
    void streamChat_toolsAndChoiceSentOnlyWhenGiven() {
        sseServer(STOP, "[DONE]");
        client().streamChat("m", MSGS, 10, d -> { }, new OpenAiClient.StreamControl());
        assertThat(requestBody.get()).doesNotContain("\"tools\"").doesNotContain("tool_choice");

        client().streamChat("m", MSGS, 10, List.of(Map.of("type", "function")), null,
                d -> { }, new OpenAiClient.StreamControl());
        assertThat(requestBody.get()).contains("\"tools\":[{\"type\":\"function\"}]").doesNotContain("tool_choice");

        client().streamChat("m", MSGS, 10, List.of(Map.of("type", "function")), "auto",
                d -> { }, new OpenAiClient.StreamControl());
        assertThat(requestBody.get()).contains("\"tool_choice\":\"auto\"");

        client().streamChat("m", MSGS, 10, List.of(), "auto", d -> { }, new OpenAiClient.StreamControl());
        assertThat(requestBody.get()).doesNotContain("\"tools\"");
    }

    @Test
    void streamChat_textOnly_hasEmptyToolCalls() {
        sseServer(delta("Hi"), STOP, "[DONE]");
        OpenAiClient.ChatResult r = client().streamChat("m", MSGS, 10, d -> { }, new OpenAiClient.StreamControl());
        assertThat(r.toolCalls()).isEmpty();
        assertThat(r.finishReason()).isEqualTo("stop");
    }

    @Test
    void streamChat_serializesToolCallAndToolMessages() {
        sseServer("[DONE]");
        List<OpenAiClient.ChatMessage> msgs = List.of(
                new OpenAiClient.ChatMessage("user", "hi"),
                OpenAiClient.ChatMessage.assistantToolCalls(List.of(new OpenAiClient.ToolCall("c1", "a", "{\"x\":1}"))),
                OpenAiClient.ChatMessage.toolResult("c1", "result"));

        client().streamChat("m", msgs, 10, d -> { }, new OpenAiClient.StreamControl());

        assertThat(requestBody.get())
                .contains("{\"role\":\"user\",\"content\":\"hi\"}")
                .contains("{\"role\":\"assistant\",\"tool_calls\":[{\"id\":\"c1\",\"type\":\"function\","
                        + "\"function\":{\"name\":\"a\",\"arguments\":\"{\\\"x\\\":1}\"}}]}")
                .contains("{\"role\":\"tool\",\"content\":\"result\",\"tool_call_id\":\"c1\"}");
    }

    @Test
    void streamChat_toolCallOnlyStream_doesNotHitFirstTokenTimeout() {
        server.createContext("/v1/chat/completions", ex -> {
            record(ex);
            ex.sendResponseHeaders(200, 0);
            try (OutputStream os = ex.getResponseBody()) {
                sse(os, toolDelta("{\"index\":0,\"id\":\"c1\",\"function\":{\"name\":\"a\",\"arguments\":\"{}\"}}"));
                try {
                    Thread.sleep(800);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                sse(os, TOOL_CALLS_END);
                sse(os, "[DONE]");
            }
        });

        OpenAiClient.ChatResult r = client(Duration.ofMillis(300), Duration.ofSeconds(10))
                .streamChat("m", MSGS, 10, d -> { }, new OpenAiClient.StreamControl());

        assertThat(r.toolCalls()).hasSize(1);
        assertThat(r.finishReason()).isEqualTo("tool_calls");
    }
}
