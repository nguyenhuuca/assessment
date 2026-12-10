package com.canhlabs.funnyapp.service.aichat;

import com.canhlabs.funnyapp.client.OpenAiClient;
import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.repo.HelpChunkRepository;
import com.canhlabs.funnyapp.repo.HelpChunkRepository.NearestRow;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HelpSearchToolTest {

    private final UserDetailDto user = UserDetailDto.builder().id(7L).role("USER").build();
    private final UserDetailDto admin = UserDetailDto.builder().id(8L).role("ADMIN").build();
    private OpenAiClient openAi;
    private HelpChunkRepository repo;
    private SimpleMeterRegistry meters;
    private HelpSearchTool tool;

    @BeforeEach
    void setUp() {
        openAi = mock(OpenAiClient.class);
        repo = mock(HelpChunkRepository.class);
        meters = new SimpleMeterRegistry();
        when(openAi.embed(anyString(), anyString())).thenReturn(new OpenAiClient.EmbeddingResult(new float[]{1f}, 9));
        tool = new HelpSearchTool(openAi, repo, new AppProperties(), JsonMapper.builder().build(), meters);
    }

    private static NearestRow hit(String heading, double distance) {
        NearestRow r = mock(NearestRow.class);
        when(r.getHeading()).thenReturn(heading);
        when(r.getSource()).thenReturn("user/a.md");
        when(r.getContent()).thenReturn("text " + heading);
        when(r.getDistance()).thenReturn(distance);
        return r;
    }

    @Test
    @SuppressWarnings("unchecked")
    void user_searchesAllAudienceOnly_andReportsTokens() {
        List<NearestRow> rows = List.of(hit("A > B", 0.2));
        when(repo.nearest(anyString(), anyString(), any(), anyInt())).thenReturn(rows);
        AtomicInteger tokens = new AtomicInteger();

        String json = tool.run(user, "{\"query\":\"cách nạp tiền\"}", tokens::addAndGet);

        verify(repo).nearest(anyString(), eq("text-embedding-3-small"), eq(List.of("all")), eq(5));
        assertThat(json).contains("\"section\":\"A > B\"").contains("\"source\":\"user/a.md\"")
                .contains("\"text\":\"text A > B\"");
        assertThat(tokens.get()).isEqualTo(9);
        assertThat(meters.get("ai.help.search").tag("audience", "all").tag("hit", "true").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void admin_searchesAllAndAdminAudiences() {
        when(repo.nearest(anyString(), anyString(), any(), anyInt())).thenReturn(List.of());

        String json = tool.run(admin, "{\"query\":\"x\"}");

        verify(repo).nearest(anyString(), anyString(), eq(List.of("all", "admin")), anyInt());
        assertThat(json).isEqualTo("{\"results\":[]}");
        assertThat(meters.get("ai.help.search").tag("audience", "admin").tag("hit", "false").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void farHits_areDropped() {
        List<NearestRow> rows = List.of(hit("near", 0.5), hit("far", 0.61));
        when(repo.nearest(anyString(), anyString(), any(), anyInt())).thenReturn(rows);

        String json = tool.run(user, "{\"query\":\"x\"}");

        assertThat(json).contains("near").doesNotContain("far");
    }

    @Test
    void invalidArguments_doNotEmbedOrQuery() {
        for (String bad : new String[]{null, "{}", "not json", "{\"query\":5}", "{\"query\":\"  \"}",
                "{\"query\":\"" + "x".repeat(301) + "\"}"}) {
            assertThat(tool.run(user, bad)).isEqualTo("{\"error\":\"invalid_argument\"}");
        }
        verify(openAi, never()).embed(anyString(), anyString());
        verify(repo, never()).nearest(anyString(), anyString(), any(), anyInt());
    }

    @Test
    void upstreamFailure_returnsUnavailable() {
        when(openAi.embed(anyString(), anyString())).thenThrow(new IllegalStateException("boom"));

        assertThat(tool.run(user, "{\"query\":\"x\"}")).isEqualTo("{\"error\":\"unavailable\"}");
    }

    @Test
    void schema_namesTheTool() {
        assertThat(HelpSearchTool.schema().toString()).contains("search_help").contains("query");
    }
}
