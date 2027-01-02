package com.canhlabs.funnyapp.service.aichat.analytics;

import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.repo.AdminAnalyticsRepository;
import com.canhlabs.funnyapp.repo.AdminAnalyticsRepository.AggRow;
import com.canhlabs.funnyapp.repo.AdminAnalyticsRepository.JobRunRow;
import com.canhlabs.funnyapp.repo.AdminAnalyticsRepository.RecentVideoRow;
import com.canhlabs.funnyapp.repo.AdminAnalyticsRepository.UsageRow;
import com.canhlabs.funnyapp.repo.AdminAnalyticsRepository.VideoValueRow;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.transaction.support.TransactionOperations;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AdminAnalyticsToolsTest {

    /** 2026-12-10 10:00 in Asia/Ho_Chi_Minh. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-10T03:00:00Z"), ZoneOffset.UTC);
    private static final OffsetDateTime DEC1 = OffsetDateTime.parse("2026-12-01T00:00:00+07:00");
    private static final OffsetDateTime DEC8 = OffsetDateTime.parse("2026-12-08T00:00:00+07:00");

    private final JsonMapper mapper = JsonMapper.builder().build();
    private AdminAnalyticsRepository repo;
    private SimpleMeterRegistry meters;
    private AdminAnalyticsTools tools;
    private final UserDetailDto admin = UserDetailDto.builder().id(1L).email("a@x.com").role("ADMIN").build();

    @BeforeEach
    void setUp() {
        repo = mock(AdminAnalyticsRepository.class);
        meters = new SimpleMeterRegistry();
        tools = new AdminAnalyticsTools(repo, mapper, meters, TransactionOperations.withoutTransaction(), CLOCK);
    }

    private JsonNode run(String tool, String args) {
        return mapper.readTree(tools.run(admin, tool, args));
    }

    private record Agg(String dimension, String key, Long count, Long amount) implements AggRow {
        public String getDimension() {
            return dimension;
        }

        public String getKey() {
            return key;
        }

        public Long getCount() {
            return count;
        }

        public Long getAmount() {
            return amount;
        }
    }

    private record Video(Long videoId, String title, Long value) implements VideoValueRow {
        public Long getVideoId() {
            return videoId;
        }

        public String getTitle() {
            return title;
        }

        public Long getValue() {
            return value;
        }
    }

    private static AggRow agg(String dimension, String key, long count, long amount) {
        return new Agg(dimension, key, count, amount);
    }

    private static VideoValueRow video(long id, String title, long value) {
        return new Video(id, title, value);
    }

    @Test
    void userStatsPassesBoundsAndBuildsBuckets() {
        when(repo.userStats(DEC1, DEC8, "week")).thenReturn(List.of(
                agg("signup", "2026-11-30", 2, 0), agg("signup", "2026-12-07", 3, 0),
                agg("role", "USER", 5, 0), agg("role", "ADMIN", 1, 0), agg("status", "ACTIVE", 6, 0),
                agg("premium_active", "all", 1, 0), agg("locked", "all", 0, 0), agg("deleted", "all", 2, 0)));

        JsonNode json = run("user_stats", "{\"from\":\"2026-12-01\",\"to\":\"2026-12-07\",\"granularity\":\"week\"}");

        assertThat(json.get("from").asString()).isEqualTo("2026-12-01");
        assertThat(json.get("to").asString()).isEqualTo("2026-12-07");
        assertThat(json.get("zone").asString()).isEqualTo("Asia/Ho_Chi_Minh");
        assertThat(json.get("signups")).hasSize(2);
        assertThat(json.get("signupsTotal").asInt()).isEqualTo(5);
        assertThat(json.get("byRole").get("USER").asInt()).isEqualTo(5);
        assertThat(json.get("premiumActive").asInt()).isEqualTo(1);
        assertThat(json.get("deleted").asInt()).isEqualTo(2);
        verify(repo).applyStatementTimeout();
    }

    @Test
    void defaultsAreLast30DaysEndingToday() {
        when(repo.userStats(any(), any(), anyString())).thenReturn(List.of());

        JsonNode json = run("user_stats", null);

        assertThat(json.get("from").asString()).isEqualTo("2026-11-11");
        assertThat(json.get("to").asString()).isEqualTo("2026-12-10");
        verify(repo).userStats(OffsetDateTime.parse("2026-11-11T00:00:00+07:00"),
                OffsetDateTime.parse("2026-12-11T00:00:00+07:00"), "day");
        assertThat(json.get("signups")).isEmpty();
        assertThat(json.get("byRole").isObject()).isTrue();
        assertThat(json.get("signupsTotal").asInt()).isZero();
    }

    @Test
    void onlyToGivenStillDefaultsFrom() {
        when(repo.activeUsers(any(), any())).thenReturn(4L);

        JsonNode json = run("active_users", "{\"to\":\"2026-12-05\"}");

        assertThat(json.get("from").asString()).isEqualTo("2026-11-06");
        assertThat(json.get("activeUsers").asInt()).isEqualTo(4);
    }

    @Test
    void revenueSumsBucketsAndMapsType() {
        when(repo.revenue(DEC1, DEC8, "day", "DONATION")).thenReturn(List.of(
                agg("2026-12-02", "DONATION", 2, 100000), agg("2026-12-03", "DONATION", 1, 50000)));

        JsonNode json = run("revenue", "{\"from\":\"2026-12-01\",\"to\":\"2026-12-07\",\"type\":\"donation\"}");

        assertThat(json.get("type").asString()).isEqualTo("DONATION");
        assertThat(json.get("totalAmountVnd").asLong()).isEqualTo(150000);
        assertThat(json.get("totalOrders").asInt()).isEqualTo(3);
        assertThat(json.get("buckets").get(0).get("amountVnd").asLong()).isEqualTo(100000);
    }

    @Test
    void revenueAllTypeSendsNull() {
        when(repo.revenue(any(), any(), anyString(), isNull())).thenReturn(List.of());

        JsonNode json = run("revenue", "{\"type\":\"all\"}");

        assertThat(json.get("type").asString()).isEqualTo("all");
        assertThat(json.get("buckets")).isEmpty();
        assertThat(json.get("totalAmountVnd").asInt()).isZero();
    }

    @Test
    void orderStatsGroupsByTypeAndReportsUnmatched() {
        when(repo.orderStats(DEC1, DEC8)).thenReturn(List.of(agg("DONATION", "PAID", 3, 90000),
                agg("DONATION", "EXPIRED", 1, 0), agg("PREMIUM", "PENDING", 2, 0), agg("UNMATCHED_TX", "all", 2, 70000)));

        JsonNode json = run("order_stats", "{\"from\":\"2026-12-01\",\"to\":\"2026-12-07\"}");

        assertThat(json.get("ordersByTypeAndStatus").get("DONATION").get("PAID").asInt()).isEqualTo(3);
        assertThat(json.get("ordersByTypeAndStatus").get("PREMIUM").get("PENDING").asInt()).isEqualTo(2);
        assertThat(json.get("unmatchedTransactions").asInt()).isEqualTo(2);
        assertThat(json.get("unmatchedAmountVnd").asLong()).isEqualTo(70000);
    }

    @ParameterizedTest
    @CsvSource({"viewers", "watch_time", "likes", "comments"})
    void topVideosRoutesMetricWithRangeAndLimit(String metric) {
        List<VideoValueRow> rows = List.of(video(9, "x".repeat(300), 7));
        when(repo.topVideosByViewers(DEC1, DEC8, 5)).thenReturn(rows);
        when(repo.topVideosByWatchTime(DEC1, DEC8, 5)).thenReturn(rows);
        when(repo.topVideosByLikes(DEC1, DEC8, 5)).thenReturn(rows);
        when(repo.topVideosByComments(DEC1, DEC8, 5)).thenReturn(rows);

        JsonNode json = run("top_videos", "{\"from\":\"2026-12-01\",\"to\":\"2026-12-07\",\"metric\":\"" + metric
                + "\",\"limit\":5}");

        assertThat(json.get("metric").asString()).isEqualTo(metric);
        assertThat(json.get("limit").asInt()).isEqualTo(5);
        assertThat(json.get("videos").get(0).get("videoId").asInt()).isEqualTo(9);
        assertThat(json.get("videos").get(0).get("title").asString()).hasSize(200);
        assertThat(json.get("videos").get(0).get("value").asInt()).isEqualTo(7);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"from\":\"2026-12-01\",\"to\":\"2026-12-07\",\"metric\":\"views\"}",
            "{\"from\":\"2026-12-01\",\"to\":\"2026-12-07\"}"})
    void topVideosViewsIsTheDefaultAndPassesInclusiveDates(String args) {
        when(repo.topVideosByViews(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7), 10))
                .thenReturn(List.of(video(3, "a", 42)));

        JsonNode json = run("top_videos", args);

        assertThat(json.get("metric").asString()).isEqualTo("views");
        assertThat(json.get("videos").get(0).get("value").asInt()).isEqualTo(42);
        verify(repo).topVideosByViews(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7), 10);
    }

    @Test
    void topVideosAllTimeIgnoresRangeAndDefaultsLimit() {
        when(repo.topVideosByViewsAllTime(10)).thenReturn(List.of(video(1, "a", 100)));

        JsonNode json = run("top_videos", "{\"metric\":\"views_all_time\"}");

        assertThat(json.get("videos")).hasSize(1);
        verify(repo).topVideosByViewsAllTime(10);
    }

    private record Recent(Long videoId, String title, String createdAt, String status, String visibility,
                          String hlsStatus) implements RecentVideoRow {
        public Long getVideoId() {
            return videoId;
        }

        public String getTitle() {
            return title;
        }

        public String getCreatedAt() {
            return createdAt;
        }

        public String getStatus() {
            return status;
        }

        public String getVisibility() {
            return visibility;
        }

        public String getHlsStatus() {
            return hlsStatus;
        }
    }

    @Test
    void recentVideosWithoutDatesListsNewestOfAllTime() {
        when(repo.recentVideos(10)).thenReturn(List.of(
                new Recent(5L, "x".repeat(300), "2026-03-01 23:15", "PUBLISHED", "HIDDEN", "READY"),
                new Recent(4L, null, null, "PROCESSING", "FEED", "NONE")));

        JsonNode json = run("recent_videos", "{}");

        assertThat(json.get("period").asString()).isEqualTo("all time");
        assertThat(json.get("zone").asString()).isEqualTo("Asia/Ho_Chi_Minh");
        assertThat(json.get("limit").asInt()).isEqualTo(10);
        JsonNode first = json.get("videos").get(0);
        assertThat(first.get("videoId").asInt()).isEqualTo(5);
        assertThat(first.get("title").asString()).hasSize(200);
        assertThat(first.get("createdAt").asString()).isEqualTo("2026-03-01 23:15");
        assertThat(first.get("status").asString()).isEqualTo("PUBLISHED");
        assertThat(first.get("visibility").asString()).isEqualTo("HIDDEN");
        assertThat(first.get("hlsStatus").asString()).isEqualTo("READY");
        assertThat(json.get("videos").get(1).get("title").asString()).isEmpty();
        assertThat(json.get("videos").get(1).get("createdAt").isNull()).isTrue();
        verify(repo).applyStatementTimeout();
        verify(repo).recentVideos(10);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"from\":\"2026-12-01\",\"to\":\"2026-12-07\",\"limit\":20}|2026-12-01|2026-12-07|20",
            "{\"from\":\"2026-12-10\",\"limit\":1}|2026-12-10|2026-12-10|1",
            "{\"to\":\"2026-12-07\"}|2026-11-08|2026-12-07|10"})
    void recentVideosFiltersWhenADateIsPassed(String args, String from, String to, int limit) {
        JsonNode json = run("recent_videos", args);

        assertThat(json.get("period").asString()).isEqualTo(from + " to " + to);
        assertThat(json.get("videos")).isEmpty();
        verify(repo).recentVideosBetween(OffsetDateTime.parse(from + "T00:00:00+07:00"),
                LocalDate.parse(to).plusDays(1).atStartOfDay(AdminAnalyticsTools.VN).toOffsetDateTime(), limit);
    }

    @Test
    void videoStatsBuildsTotals() {
        when(repo.videoStats(any(), any())).thenReturn(List.of(agg("new", "all", 4, 0), agg("status", "PUBLISHED", 10, 0),
                agg("visibility", "FEED", 9, 0), agg("hls_status", "READY", 8, 0), agg("file_size", "all", 10, 5000)));

        JsonNode json = run("video_stats", "{}");

        assertThat(json.get("newVideos").asInt()).isEqualTo(4);
        assertThat(json.get("byStatus").get("PUBLISHED").asInt()).isEqualTo(10);
        assertThat(json.get("byHlsStatus").get("READY").asInt()).isEqualTo(8);
        assertThat(json.get("totalFileSizeBytes").asLong()).isEqualTo(5000);
    }

    private record Job(String jobName, String result, Long runs, String lastAt, String lastError)
            implements JobRunRow {
        public String getJobName() {
            return jobName;
        }

        public String getResult() {
            return result;
        }

        public Long getRuns() {
            return runs;
        }

        public String getLastAt() {
            return lastAt;
        }

        public String getLastError() {
            return lastError;
        }
    }

    private static JobRunRow job(String name, String result, long runs, String at, String error) {
        return new Job(name, result, runs, at, error);
    }

    @Test
    void jobRunsGroupsByJobAndKeepsFailureInfo() {
        when(repo.jobRuns(any(), any(), isNull())).thenReturn(List.of(
                job("backup", "SUCCESS", 5, "2026-12-09T01:00:00", null),
                job("backup", "FAILED", 1, "2026-12-08T01:00:00", "e".repeat(300)),
                job("sync", "SUCCESS", 7, "2026-12-09T02:00:00", null)));

        JsonNode json = run("job_runs", "{}");

        assertThat(json.get("jobs")).hasSize(2);
        JsonNode backup = json.get("jobs").get(0);
        assertThat(backup.get("jobName").asString()).isEqualTo("backup");
        assertThat(backup.get("runsByResult").get("FAILED").asInt()).isEqualTo(1);
        assertThat(backup.get("lastFailureAt").asString()).isEqualTo("2026-12-08T01:00:00");
        assertThat(backup.get("lastError").asString()).hasSize(200);
        assertThat(json.get("jobs").get(1).get("lastError").isNull()).isTrue();
    }

    @Test
    void jobRunsResultFilterIsUppercased() {
        when(repo.jobRuns(any(), any(), anyString())).thenReturn(List.of());

        JsonNode json = run("job_runs", "{\"result\":\"failed\"}");

        assertThat(json.get("jobs")).isEmpty();
        verify(repo).jobRuns(any(), any(), org.mockito.ArgumentMatchers.eq("FAILED"));
    }

    @Test
    void reportStatsTotalsTypes() {
        when(repo.reportStats(any(), any())).thenReturn(List.of(agg("type", "BUG", 3, 0), agg("type", "ISSUE", 1, 0),
                agg("status", "CREATED", 4, 0), agg("auto_label", "NONE", 4, 0)));

        JsonNode json = run("report_stats", "{}");

        assertThat(json.get("total").asInt()).isEqualTo(4);
        assertThat(json.get("byAutoLabel").get("NONE").asInt()).isEqualTo(4);
    }

    @Test
    void commentModerationBuildsMaps() {
        when(repo.commentModeration(any(), any())).thenReturn(List.of(agg("status", "VISIBLE", 8, 0),
                agg("status", "REMOVED", 2, 0), agg("removed_reason", "SPAM", 2, 0)));

        JsonNode json = run("comment_moderation", "{}");

        assertThat(json.get("byStatus").get("REMOVED").asInt()).isEqualTo(2);
        assertThat(json.get("removedByReason").get("SPAM").asInt()).isEqualTo(2);
    }

    private record Use(String dimension, Long messages, Long inputTokens, Long outputTokens, Long costMicroUsd,
                       Long users) implements UsageRow {
        public String getDimension() {
            return dimension;
        }

        public Long getMessages() {
            return messages;
        }

        public Long getInputTokens() {
            return inputTokens;
        }

        public Long getOutputTokens() {
            return outputTokens;
        }

        public Long getCostMicroUsd() {
            return costMicroUsd;
        }

        public Long getUsers() {
            return users;
        }
    }

    private static UsageRow usage(String dim, long msgs, long in, long out, long micro, long users) {
        return new Use(dim, msgs, in, out, micro, users);
    }

    @Test
    void aiChatUsageSeparatesSystemRow() {
        when(repo.aiChatUsage(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7))).thenReturn(List.of(
                usage("system", 0, 1000, 0, 20_000, 1), usage("users", 12, 500, 300, 1_500_000, 3)));

        JsonNode json = run("ai_chat_usage", "{\"from\":\"2026-12-01\",\"to\":\"2026-12-07\"}");

        assertThat(json.get("messages").asInt()).isEqualTo(12);
        assertThat(json.get("costUsd").asDouble()).isEqualTo(1.5);
        assertThat(json.get("distinctUsers").asInt()).isEqualTo(3);
        assertThat(json.get("systemTokens").asInt()).isEqualTo(1000);
        assertThat(json.get("systemCostUsd").asDouble()).isEqualTo(0.02);
    }

    @Test
    void aiChatUsageEmptyGivesZeros() {
        when(repo.aiChatUsage(any(), any())).thenReturn(List.of());

        JsonNode json = run("ai_chat_usage", "{}");

        assertThat(json.get("messages").asInt()).isZero();
        assertThat(json.get("costUsd").asDouble()).isZero();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "user_stats|{\"from\":\"2026/12/01\"}|invalid_date",
            "user_stats|{\"to\":\"2026-13-01\"}|invalid_date",
            "user_stats|{\"from\":20261201}|invalid_date",
            "user_stats|{\"from\":\"2026-12-09\",\"to\":\"2026-12-01\"}|invalid_range",
            "revenue|{\"from\":\"2025-01-01\",\"to\":\"2026-12-01\"}|invalid_range",
            "user_stats|{\"granularity\":\"hour\"}|invalid_argument",
            "revenue|{\"type\":\"REFUND\"}|invalid_argument",
            "revenue|{\"type\":5}|invalid_argument",
            "top_videos|{\"metric\":\"shares\"}|invalid_argument",
            "top_videos|{\"limit\":0}|invalid_argument",
            "top_videos|{\"limit\":21}|invalid_argument",
            "top_videos|{\"limit\":\"5\"}|invalid_argument",
            "top_videos|{\"limit\":2.5}|invalid_argument",
            "recent_videos|{\"limit\":0}|invalid_argument",
            "recent_videos|{\"limit\":21}|invalid_argument",
            "recent_videos|{\"from\":\"today\"}|invalid_date",
            "job_runs|{\"result\":\"BROKEN\"}|invalid_argument",
            "job_runs|not json|invalid_argument",
            "job_runs|[1,2]|invalid_argument",
            "drop_table|{}|unknown_tool"})
    void invalidInputRunsNoQuery(String tool, String args, String error) {
        assertThat(run(tool, args).get("error").asString()).isEqualTo(error);

        verifyNoInteractions(repo);
    }

    @Test
    void rangeOf366DaysIsAllowedAnd367Rejected() {
        when(repo.activeUsers(any(), any())).thenReturn(0L);

        assertThat(run("active_users", "{\"from\":\"2025-12-10\",\"to\":\"2026-12-10\"}").has("error")).isFalse();
        assertThat(run("active_users", "{\"from\":\"2025-12-09\",\"to\":\"2026-12-10\"}").get("error").asString())
                .isEqualTo("invalid_range");
    }

    @Test
    void nonAdminRunsNoQuery() {
        for (String role : new String[]{"USER", "CONTRIBUTOR", null}) {
            UserDetailDto user = UserDetailDto.builder().id(2L).role(role).build();
            assertThat(mapper.readTree(tools.run(user, "revenue", "{}")).get("error").asString())
                    .isEqualTo("forbidden");
        }
        assertThat(mapper.readTree(tools.run(null, "revenue", "{}")).get("error").asString()).isEqualTo("forbidden");

        verifyNoInteractions(repo);
    }

    @Test
    void superAdminIsAllowed() {
        when(repo.activeUsers(any(), any())).thenReturn(1L);
        UserDetailDto root = UserDetailDto.builder().id(3L).role("SUPER_ADMIN").build();

        assertThat(mapper.readTree(tools.run(root, "active_users", "{}")).get("activeUsers").asInt()).isEqualTo(1);
    }

    @Test
    void databaseErrorReturnsUnavailable() {
        when(repo.activeUsers(any(), any())).thenThrow(new IllegalStateException("canceling statement"));

        assertThat(run("active_users", "{}").get("error").asString()).isEqualTo("unavailable");
        assertThat(meters.counter("ai.analytics.tool.calls", "tool", "active_users", "ok", "false").count())
                .isEqualTo(1.0);
    }

    @Test
    void countsEachCallByToolAndOutcome() {
        when(repo.activeUsers(any(), any())).thenReturn(1L);

        run("active_users", "{}");
        run("active_users", "{\"from\":\"bad\"}");
        run("made_up", "{}");

        assertThat(meters.counter("ai.analytics.tool.calls", "tool", "active_users", "ok", "true").count()).isEqualTo(1.0);
        assertThat(meters.counter("ai.analytics.tool.calls", "tool", "active_users", "ok", "false").count()).isEqualTo(1.0);
        assertThat(meters.counter("ai.analytics.tool.calls", "tool", "unknown", "ok", "false").count()).isEqualTo(1.0);
    }

    @Test
    void everyKnownToolIsDispatched() {
        for (String name : AdminAnalyticsTools.TOOL_NAMES) {
            assertThat(run(name, "{}").has("error")).as(name).isFalse();
        }
        verify(repo).topVideosByViews(any(), any(), anyInt());
    }
}
