package com.canhlabs.funnyapp.client;

import com.canhlabs.funnyapp.exception.OpenAiTimeoutException;
import com.canhlabs.funnyapp.exception.OpenAiUpstreamException;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * OpenAI REST client on the JDK HttpClient: embeddings, streamed (SSE) chat completions and one-shot image description.
 * Neither the API key nor any message content is ever logged (status and lengths only).
 */
@Slf4j
@Component
public class OpenAiClient {

    /** One chat message sent to the model. */
    public record ChatMessage(String role, String content, List<ToolCall> toolCalls, String toolCallId) {
        public ChatMessage(String role, String content) {
            this(role, content, null, null);
        }

        /** Assistant message that requests tool calls (no text content). */
        public static ChatMessage assistantToolCalls(List<ToolCall> calls) {
            return new ChatMessage("assistant", null, calls, null);
        }

        /** Tool result answering the call {@code toolCallId}. */
        public static ChatMessage toolResult(String toolCallId, String content) {
            return new ChatMessage("tool", content, null, toolCallId);
        }

        Map<String, Object> toWire() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("role", role);
            if (content != null) {
                m.put("content", content);
            }
            if (toolCalls != null && !toolCalls.isEmpty()) {
                List<Map<String, Object>> calls = new ArrayList<>();
                for (ToolCall c : toolCalls) {
                    Map<String, Object> fn = new LinkedHashMap<>();
                    fn.put("name", c.name());
                    fn.put("arguments", c.arguments());
                    Map<String, Object> call = new LinkedHashMap<>();
                    call.put("id", c.id());
                    call.put("type", "function");
                    call.put("function", fn);
                    calls.add(call);
                }
                m.put("tool_calls", calls);
            }
            if (toolCallId != null) {
                m.put("tool_call_id", toolCallId);
            }
            return m;
        }
    }

    /** One function call requested by the model; {@code arguments} is the raw JSON string. */
    public record ToolCall(String id, String name, String arguments) {
    }

    /** Embedding vector plus the prompt tokens billed for it. */
    public record EmbeddingResult(float[] vector, int promptTokens) {
    }

    /** Final outcome of a streamed chat; {@code cancelled} is true when the caller aborted it. */
    public record ChatResult(int promptTokens, int completionTokens, String finishReason, boolean cancelled,
                        List<ToolCall> toolCalls) {
    }

    /** Text written about an image plus the tokens billed for it. */
    public record VisionResult(String text, int promptTokens, int completionTokens) {
    }

    /** Lets the caller abort a running {@link #streamChat} from another thread. */
    public static final class StreamControl {
        private volatile boolean cancelled;
        private volatile Runnable closer;

        public void cancel() {
            cancelled = true;
            Runnable c = closer;
            if (c != null) {
                c.run();
            }
        }

        public boolean isCancelled() {
            return cancelled;
        }

        void bind(Runnable closer) {
            this.closer = closer;
            if (cancelled) {
                closer.run();
            }
        }
    }

    private final HttpClient client;
    private final JsonMapper mapper;
    private final String key;
    private final String base;
    private final Duration firstTokenTimeout;
    private final Duration totalTimeout;
    private final ScheduledExecutorService watchdog = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "openai-watchdog");
        t.setDaemon(true);
        return t;
    });

    @Autowired
    public OpenAiClient(JsonMapper mapper,
                        @Value("${app.gpt-key:}") String key,
                        @Value("${app.ai-chat.openai-base-url:https://api.openai.com/v1}") String base,
                        @Value("${app.ai-chat.first-token-timeout:20s}") Duration firstTokenTimeout,
                        @Value("${app.ai-chat.total-timeout:60s}") Duration totalTimeout) {
        this(HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(5))
                .build(), mapper, key, base, firstTokenTimeout, totalTimeout);
    }

    OpenAiClient(HttpClient client, JsonMapper mapper, String key, String base,
                 Duration firstTokenTimeout, Duration totalTimeout) {
        this.client = client;
        this.mapper = mapper;
        this.key = key;
        this.base = base.replaceAll("/+$", "");
        this.firstTokenTimeout = firstTokenTimeout;
        this.totalTimeout = totalTimeout;
    }

    @PreDestroy
    void shutdown() {
        watchdog.shutdownNow();
    }

    public EmbeddingResult embed(String model, String text) {
        try {
            String json = mapper.writeValueAsString(Map.of("model", model, "input", text));
            HttpRequest request = request("/embeddings", json).timeout(totalTimeout).build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                log.warn("OpenAI embeddings failed: HTTP {}", response.statusCode());
                throw new OpenAiUpstreamException(response.statusCode(), "openai.http." + response.statusCode());
            }
            JsonNode root = mapper.readTree(response.body());
            JsonNode arr = root.path("data").path(0).path("embedding");
            if (!arr.isArray() || arr.isEmpty()) {
                throw new OpenAiUpstreamException(0, "openai.badResponse");
            }
            float[] vector = new float[arr.size()];
            for (int i = 0; i < vector.length; i++) {
                vector[i] = (float) arr.get(i).asDouble();
            }
            return new EmbeddingResult(vector, root.path("usage").path("prompt_tokens").asInt(0));
        } catch (OpenAiUpstreamException e) {
            throw e;
        } catch (HttpTimeoutException e) {
            log.warn("OpenAI embeddings timed out");
            throw new OpenAiTimeoutException("openai.timeout");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OpenAiUpstreamException(0, "openai.interrupted", e);
        } catch (IOException | RuntimeException e) {
            log.warn("OpenAI embeddings failed: {}", e.getClass().getSimpleName());
            throw new OpenAiUpstreamException(0, "openai.io", e);
        }
    }

    /**
     * Describes one image (chat completions, not streamed). {@code imageUrl} is an https URL or a base64 data URL;
     * {@code detail: low} keeps the image at a fixed small token cost.
     */
    public VisionResult describeImage(String model, String system, String userText, String imageUrl, int maxTokens) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", model);
            body.put("messages", List.of(
                    Map.of("role", "system", "content", system),
                    Map.of("role", "user", "content", List.of(
                            Map.of("type", "text", "text", userText),
                            Map.of("type", "image_url", "image_url", Map.of("url", imageUrl, "detail", "low"))))));
            body.put("max_tokens", maxTokens);
            HttpRequest request = request("/chat/completions", mapper.writeValueAsString(body)).timeout(totalTimeout).build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                log.warn("OpenAI vision failed: HTTP {}", response.statusCode());
                throw new OpenAiUpstreamException(response.statusCode(), "openai.http." + response.statusCode());
            }
            JsonNode root = mapper.readTree(response.body());
            String text = root.path("choices").path(0).path("message").path("content").asString("").trim();
            if (text.isEmpty()) {
                throw new OpenAiUpstreamException(0, "openai.badResponse");
            }
            JsonNode usage = root.path("usage");
            return new VisionResult(text, usage.path("prompt_tokens").asInt(0), usage.path("completion_tokens").asInt(0));
        } catch (OpenAiUpstreamException e) {
            throw e;
        } catch (HttpTimeoutException e) {
            log.warn("OpenAI vision timed out");
            throw new OpenAiTimeoutException("openai.timeout");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OpenAiUpstreamException(0, "openai.interrupted", e);
        } catch (IOException | RuntimeException e) {
            log.warn("OpenAI vision failed: {}", e.getClass().getSimpleName());
            throw new OpenAiUpstreamException(0, "openai.io", e);
        }
    }

    public ChatResult streamChat(String model, List<ChatMessage> messages, int maxTokens,
                                 Consumer<String> onDelta, StreamControl control) {
        return streamChat(model, messages, maxTokens, null, null, onDelta, control);
    }

    public ChatResult streamChat(String model, List<ChatMessage> messages, int maxTokens,
                                 List<Map<String, Object>> tools, String toolChoice,
                                 Consumer<String> onDelta, StreamControl control) {
        String json;
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", model);
            body.put("messages", messages.stream().map(ChatMessage::toWire).toList());
            body.put("max_tokens", maxTokens);
            if (tools != null && !tools.isEmpty()) {
                body.put("tools", tools);
            }
            if (toolChoice != null) {
                body.put("tool_choice", toolChoice);
            }
            body.put("stream", true);
            body.put("stream_options", Map.of("include_usage", true));
            json = mapper.writeValueAsString(body);
        } catch (RuntimeException e) {
            throw new OpenAiUpstreamException(0, "openai.io", e);
        }
        HttpRequest request = request("/chat/completions", json).build();

        AtomicBoolean firstTokenTimedOut = new AtomicBoolean();
        AtomicBoolean totalTimedOut = new AtomicBoolean();
        AtomicReference<InputStream> stream = new AtomicReference<>();
        CompletableFuture<HttpResponse<InputStream>> future =
                client.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream());
        Runnable abort = () -> {
            future.cancel(true);
            closeQuietly(stream.get());
        };
        control.bind(abort);
        ScheduledFuture<?> firstTokenTimer = watchdog.schedule(() -> {
            firstTokenTimedOut.set(true);
            abort.run();
        }, firstTokenTimeout.toMillis(), TimeUnit.MILLISECONDS);
        ScheduledFuture<?> totalTimer = watchdog.schedule(() -> {
            totalTimedOut.set(true);
            abort.run();
        }, totalTimeout.toMillis(), TimeUnit.MILLISECONDS);

        int promptTokens = 0;
        int completionTokens = 0;
        String finishReason = null;
        Map<Integer, String[]> pending = new TreeMap<>();
        try {
            HttpResponse<InputStream> response = future.get();
            stream.set(response.body());
            if (control.isCancelled() || firstTokenTimedOut.get() || totalTimedOut.get()) {
                abort.run();
            }
            if (response.statusCode() != 200) {
                log.warn("OpenAI chat failed: HTTP {}", response.statusCode());
                throw new OpenAiUpstreamException(response.statusCode(), "openai.http." + response.statusCode());
            }
            boolean gotToken = false;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                String line;
                while (!control.isCancelled() && (line = reader.readLine()) != null) {
                    if (!line.startsWith("data:")) {
                        continue;
                    }
                    String data = line.substring(5).trim();
                    if (data.isEmpty()) {
                        continue;
                    }
                    if ("[DONE]".equals(data)) {
                        break;
                    }
                    JsonNode chunk = mapper.readTree(data);
                    JsonNode choice = chunk.path("choices").path(0);
                    String delta = choice.path("delta").path("content").asString("");
                    if (!delta.isEmpty()) {
                        if (!gotToken) {
                            gotToken = true;
                            firstTokenTimer.cancel(false);
                        }
                        onDelta.accept(delta);
                    }
                    JsonNode calls = choice.path("delta").path("tool_calls");
                    if (calls.isArray() && !calls.isEmpty()) {
                        if (!gotToken) {
                            gotToken = true;
                            firstTokenTimer.cancel(false);
                        }
                        for (JsonNode c : calls) {
                            String[] acc = pending.computeIfAbsent(c.path("index").asInt(0),
                                    i -> new String[]{"", "", ""});
                            if (c.hasNonNull("id")) {
                                acc[0] = c.get("id").asString();
                            }
                            JsonNode fn = c.path("function");
                            if (fn.hasNonNull("name")) {
                                acc[1] = fn.get("name").asString();
                            }
                            if (fn.hasNonNull("arguments")) {
                                acc[2] += fn.get("arguments").asString();
                            }
                        }
                    }
                    if (choice.hasNonNull("finish_reason")) {
                        finishReason = choice.get("finish_reason").asString();
                    }
                    JsonNode usage = chunk.path("usage");
                    if (usage.isObject()) {
                        promptTokens = usage.path("prompt_tokens").asInt(0);
                        completionTokens = usage.path("completion_tokens").asInt(0);
                    }
                }
            }
            if (totalTimedOut.get() || firstTokenTimedOut.get()) {
                throw timeout();
            }
            return new ChatResult(promptTokens, completionTokens, finishReason, control.isCancelled(), toCalls(pending));
        } catch (OpenAiUpstreamException | OpenAiTimeoutException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            abort.run();
            throw new OpenAiUpstreamException(0, "openai.interrupted", e);
        } catch (ExecutionException | IOException | RuntimeException e) {
            if (firstTokenTimedOut.get() || totalTimedOut.get()) {
                throw timeout();
            }
            if (control.isCancelled()) {
                return new ChatResult(promptTokens, completionTokens, finishReason, true, toCalls(pending));
            }
            Throwable cause = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
            if (cause instanceof HttpTimeoutException) {
                throw timeout();
            }
            log.warn("OpenAI chat failed: {}", cause.getClass().getSimpleName());
            throw new OpenAiUpstreamException(0, "openai.io", cause);
        } finally {
            firstTokenTimer.cancel(false);
            totalTimer.cancel(false);
            abort.run();
        }
    }

    private static List<ToolCall> toCalls(Map<Integer, String[]> pending) {
        return pending.values().stream().map(a -> new ToolCall(a[0], a[1], a[2])).toList();
    }

    private OpenAiTimeoutException timeout() {
        log.warn("OpenAI chat timed out");
        return new OpenAiTimeoutException("openai.timeout");
    }

    private HttpRequest.Builder request(String path, String json) {
        return HttpRequest.newBuilder(URI.create(base + path))
                .header("Authorization", "Bearer " + key)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json));
    }

    private static void closeQuietly(InputStream in) {
        if (in != null) {
            try {
                in.close();
            } catch (IOException ignored) {
                // closing only to unblock a reader
            }
        }
    }
}
