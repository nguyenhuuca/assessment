package com.canhlabs.funnyapp.service.aichat;

import com.canhlabs.funnyapp.client.OpenAiClient;
import com.canhlabs.funnyapp.client.OpenAiClient.EmbeddingResult;
import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.repo.HelpChunkRepository;
import com.canhlabs.funnyapp.repo.HelpChunkRepository.NearestRow;
import com.canhlabs.funnyapp.utils.AdminRoles;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

/**
 * The {@code search_help} chat tool (ADR-0045 amendment): embeds the question and returns the nearest help-doc chunks
 * the caller may read. The audience comes from the caller's role, never from the model's arguments. The query text is
 * never logged.
 */
@Slf4j
@Component
public class HelpSearchTool {

    public static final String NAME = "search_help";
    static final int MAX_QUERY = 300;
    static final int LIMIT = 5;
    private static final String INVALID = "{\"error\":\"invalid_argument\"}";
    private static final String UNAVAILABLE = "{\"error\":\"unavailable\"}";

    private final OpenAiClient openAi;
    private final HelpChunkRepository chunks;
    private final AppProperties props;
    private final JsonMapper mapper;
    private final MeterRegistry meters;

    public HelpSearchTool(OpenAiClient openAi, HelpChunkRepository chunks, AppProperties props, JsonMapper mapper,
                          MeterRegistry meters) {
        this.openAi = openAi;
        this.chunks = chunks;
        this.props = props;
        this.mapper = mapper;
        this.meters = meters;
    }

    /** OpenAI function-tool schema. */
    public static Map<String, Object> schema() {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("type", "string");
        query.put("minLength", 1);
        query.put("maxLength", MAX_QUERY);
        query.put("description", "The question, in the user's own words.");
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("type", "object");
        parameters.put("properties", Map.of("query", query));
        parameters.put("required", List.of("query"));
        parameters.put("additionalProperties", false);
        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", NAME);
        function.put("description", "Search the Funny App help docs. Use it for questions about how Funny App "
                + "features, screens, rules and workflows work. Not for finding videos.");
        function.put("parameters", parameters);
        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("function", function);
        return tool;
    }

    public String run(UserDetailDto user, String argumentsJson) {
        return run(user, argumentsJson, tokens -> { });
    }

    /** Runs one call; {@code embeddingTokens} receives the embedding tokens spent. Never throws. */
    public String run(UserDetailDto user, String argumentsJson, IntConsumer embeddingTokens) {
        long start = System.nanoTime();
        String query = parseQuery(argumentsJson);
        if (query == null) {
            return INVALID;
        }
        boolean admin = AdminRoles.isAdmin(user);
        String audience = admin ? "admin" : "all";
        try {
            AppProperties.AiChat cfg = props.getAiChat();
            EmbeddingResult emb = openAi.embed(cfg.getEmbeddingModel(), query);
            embeddingTokens.accept(emb.promptTokens());
            List<String> audiences = admin ? List.of("all", "admin") : List.of("all");
            List<NearestRow> rows = chunks.nearest(VideoEmbeddingService.vectorLiteral(emb.vector()),
                    cfg.getEmbeddingModel(), audiences, LIMIT);
            double floor = cfg.getHelpMaxDistance();
            List<NearestRow> hits = rows.stream()
                    .filter(r -> r.getDistance() != null && r.getDistance() <= floor).toList();
            List<Map<String, String>> results = hits.stream().map(r -> Map.of(
                    "section", String.valueOf(r.getHeading()),
                    "source", String.valueOf(r.getSource()),
                    "text", String.valueOf(r.getContent()))).toList();
            String top = hits.isEmpty() ? "-" : String.format("%.3f", hits.get(0).getDistance());
            log.info("ai.help.search user={} audience={} hits={} top={} ms={}", user == null ? null : user.getId(),
                    audience, hits.size(), top, (System.nanoTime() - start) / 1_000_000);
            meters.counter("ai.help.search", "audience", audience, "hit", String.valueOf(!hits.isEmpty()))
                    .increment();
            return mapper.writeValueAsString(Map.of("results", results));
        } catch (RuntimeException e) {
            log.warn("ai.help.search failed: {}", e.getClass().getSimpleName());
            return UNAVAILABLE;
        }
    }

    private String parseQuery(String argumentsJson) {
        try {
            JsonNode node = mapper.readTree(argumentsJson == null ? "{}" : argumentsJson).path("query");
            if (!node.isString()) {
                return null;
            }
            String q = node.asString().trim();
            return q.isEmpty() || q.length() > MAX_QUERY ? null : q;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
