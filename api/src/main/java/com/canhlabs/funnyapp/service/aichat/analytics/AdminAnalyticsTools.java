package com.canhlabs.funnyapp.service.aichat.analytics;

import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.repo.AdminAnalyticsRepository;
import com.canhlabs.funnyapp.utils.AdminRoles;
import com.canhlabs.funnyapp.repo.AdminAnalyticsRepository.AggRow;
import com.canhlabs.funnyapp.repo.AdminAnalyticsRepository.JobRunRow;
import com.canhlabs.funnyapp.repo.AdminAnalyticsRepository.RecentVideoRow;
import com.canhlabs.funnyapp.repo.AdminAnalyticsRepository.UsageRow;
import com.canhlabs.funnyapp.repo.AdminAnalyticsRepository.VideoValueRow;
import com.canhlabs.funnyapp.service.aichat.analytics.AnalyticsResults.ActiveUsers;
import com.canhlabs.funnyapp.service.aichat.analytics.AnalyticsResults.AiChatUsage;
import com.canhlabs.funnyapp.service.aichat.analytics.AnalyticsResults.Bucket;
import com.canhlabs.funnyapp.service.aichat.analytics.AnalyticsResults.CommentModeration;
import com.canhlabs.funnyapp.service.aichat.analytics.AnalyticsResults.JobRuns;
import com.canhlabs.funnyapp.service.aichat.analytics.AnalyticsResults.JobSummary;
import com.canhlabs.funnyapp.service.aichat.analytics.AnalyticsResults.RecentVideo;
import com.canhlabs.funnyapp.service.aichat.analytics.AnalyticsResults.RecentVideos;
import com.canhlabs.funnyapp.service.aichat.analytics.AnalyticsResults.OrderStats;
import com.canhlabs.funnyapp.service.aichat.analytics.AnalyticsResults.ReportStats;
import com.canhlabs.funnyapp.service.aichat.analytics.AnalyticsResults.Revenue;
import com.canhlabs.funnyapp.service.aichat.analytics.AnalyticsResults.RevenueBucket;
import com.canhlabs.funnyapp.service.aichat.analytics.AnalyticsResults.TopVideos;
import com.canhlabs.funnyapp.service.aichat.analytics.AnalyticsResults.UserStats;
import com.canhlabs.funnyapp.service.aichat.analytics.AnalyticsResults.VideoStats;
import com.canhlabs.funnyapp.service.aichat.analytics.AnalyticsResults.VideoValue;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Runs the fixed, read-only analytics tools for the AI admin chat (ADR-0045, spec-ai-admin-analytics FR-3..FR-5).
 * The caller's role is checked again here, arguments are validated before any query, each call runs at most one
 * aggregate query in a read-only transaction with a 2 s statement timeout, and every call is audit-logged by user id.
 * Problems come back as {@code {"error":"<code>"}} so the model can correct itself.
 */
@Slf4j
@Component
public class AdminAnalyticsTools {

    public static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    static final Set<String> TOOL_NAMES = Set.of("user_stats", "active_users", "revenue", "order_stats", "top_videos",
            "video_stats", "recent_videos", "job_runs", "report_stats", "comment_moderation", "ai_chat_usage");
    static final int MAX_RANGE_DAYS = 366;
    static final int DEFAULT_RANGE_DAYS = 30;
    static final int DEFAULT_LIMIT = 10;
    static final int MAX_LIMIT = 20;
    static final int MAX_TEXT = 200;
    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Set<String> GRANULARITIES = Set.of("day", "week", "month");
    private static final Set<String> METRICS = Set.of("views", "viewers", "watch_time", "likes", "comments", "views_all_time");
    private static final Set<String> PAY_TYPES = Set.of("DONATION", "PREMIUM");
    private static final Set<String> JOB_RESULTS = Set.of("SUCCESS", "FAILED", "SKIPPED");

    private final AdminAnalyticsRepository repo;
    private final JsonMapper mapper;
    private final MeterRegistry meters;
    private final TransactionOperations tx;
    private final Clock clock;

    @Autowired
    public AdminAnalyticsTools(AdminAnalyticsRepository repo, JsonMapper mapper, MeterRegistry meters,
                               PlatformTransactionManager txManager) {
        this(repo, mapper, meters, readOnly(txManager), Clock.systemUTC());
    }

    AdminAnalyticsTools(AdminAnalyticsRepository repo, JsonMapper mapper, MeterRegistry meters,
                        TransactionOperations tx, Clock clock) {
        this.repo = repo;
        this.mapper = mapper;
        this.meters = meters;
        this.tx = tx;
        this.clock = clock;
    }

    private static TransactionTemplate readOnly(PlatformTransactionManager manager) {
        TransactionTemplate template = new TransactionTemplate(manager);
        template.setReadOnly(true);
        return template;
    }

    /** Runs one tool call and returns the JSON for the model. Never throws. */
    public String run(UserDetailDto user, String toolName, String argumentsJson) {
        long start = System.nanoTime();
        String tool = TOOL_NAMES.contains(toolName) ? toolName : "unknown";
        Outcome outcome;
        boolean ok = true;
        try {
            if (!AdminRoles.isAdmin(user)) {
                throw new ToolError("forbidden");
            }
            if (!TOOL_NAMES.contains(toolName)) {
                throw new ToolError("unknown_tool");
            }
            outcome = dispatch(toolName, parseArgs(argumentsJson));
        } catch (ToolError e) {
            ok = false;
            outcome = new Outcome(Map.of("error", e.code), 0, "-");
        } catch (RuntimeException e) {
            ok = false;
            log.warn("ai.analytics tool={} failed: {}", tool, e.getClass().getSimpleName());
            outcome = new Outcome(Map.of("error", "unavailable"), 0, "-");
        }
        long ms = (System.nanoTime() - start) / 1_000_000;
        log.info("ai.analytics tool={} user={} args={} rows={} ms={} ok={}", tool, user == null ? null : user.getId(),
                outcome.args, outcome.rows, ms, ok);
        meters.counter("ai.analytics.tool.calls", "tool", tool, "ok", String.valueOf(ok)).increment();
        return mapper.writeValueAsString(outcome.payload);
    }

    private Outcome dispatch(String tool, Map<String, Object> args) {
        Range range = range(args);
        return switch (tool) {
            case "user_stats" -> userStats(range, enumArg(args, "granularity", GRANULARITIES, "day", false));
            case "active_users" -> activeUsers(range);
            case "revenue" -> revenue(range, enumArg(args, "granularity", GRANULARITIES, "day", false),
                    payType(args));
            case "order_stats" -> orderStats(range);
            case "top_videos" -> topVideos(range, enumArg(args, "metric", METRICS, "views", false), limit(args));
            case "video_stats" -> videoStats(range);
            // No date filter unless the model asked for one: the default window would hide older uploads.
            case "recent_videos" -> recentVideos(args.get("from") == null && args.get("to") == null ? null : range,
                    limit(args));
            case "job_runs" -> jobRuns(range, jobResult(args));
            case "report_stats" -> reportStats(range);
            case "comment_moderation" -> commentModeration(range);
            default -> aiChatUsage(range);
        };
    }

    // ---- tools -------------------------------------------------------------------------------------------------

    private Outcome userStats(Range r, String gran) {
        List<AggRow> rows = read(() -> repo.userStats(r.start(), r.end(), gran));
        List<Bucket> signups = new ArrayList<>();
        long total = 0;
        for (AggRow row : rows) {
            if ("signup".equals(row.getDimension())) {
                signups.add(new Bucket(row.getKey(), n(row.getCount())));
                total += n(row.getCount());
            }
        }
        return new Outcome(new UserStats(r.fromText(), r.toText(), r.zone(), gran, signups, total,
                map(rows, "role"), map(rows, "status"), single(rows, "premium_active"), single(rows, "locked"),
                single(rows, "deleted")), rows.size(), r.describe("granularity=" + gran));
    }

    private Outcome activeUsers(Range r) {
        Long count = read(() -> repo.activeUsers(r.start(), r.end()));
        return new Outcome(new ActiveUsers(r.fromText(), r.toText(), r.zone(), n(count)), 1, r.describe(null));
    }

    private Outcome revenue(Range r, String gran, String type) {
        List<AggRow> rows = read(() -> repo.revenue(r.start(), r.end(), gran, type));
        List<RevenueBucket> buckets = new ArrayList<>();
        long amount = 0;
        long orders = 0;
        for (AggRow row : rows) {
            buckets.add(new RevenueBucket(row.getDimension(), row.getKey(), n(row.getCount()), n(row.getAmount())));
            amount += n(row.getAmount());
            orders += n(row.getCount());
        }
        return new Outcome(new Revenue(r.fromText(), r.toText(), r.zone(), gran, type == null ? "all" : type, buckets,
                amount, orders), rows.size(), r.describe("granularity=" + gran + ",type=" + (type == null ? "all" : type)));
    }

    private Outcome orderStats(Range r) {
        List<AggRow> rows = read(() -> repo.orderStats(r.start(), r.end()));
        Map<String, Map<String, Long>> byType = new LinkedHashMap<>();
        long unmatched = 0;
        long unmatchedAmount = 0;
        for (AggRow row : rows) {
            if ("UNMATCHED_TX".equals(row.getDimension())) {
                unmatched += n(row.getCount());
                unmatchedAmount += n(row.getAmount());
            } else {
                byType.computeIfAbsent(row.getDimension(), k -> new LinkedHashMap<>()).put(row.getKey(), n(row.getCount()));
            }
        }
        return new Outcome(new OrderStats(r.fromText(), r.toText(), r.zone(), byType, unmatched, unmatchedAmount),
                rows.size(), r.describe(null));
    }

    private Outcome topVideos(Range r, String metric, int limit) {
        List<VideoValueRow> rows = read(() -> switch (metric) {
            case "watch_time" -> repo.topVideosByWatchTime(r.start(), r.end(), limit);
            case "likes" -> repo.topVideosByLikes(r.start(), r.end(), limit);
            case "comments" -> repo.topVideosByComments(r.start(), r.end(), limit);
            case "views_all_time" -> repo.topVideosByViewsAllTime(limit);
            case "viewers" -> repo.topVideosByViewers(r.start(), r.end(), limit);
            default -> repo.topVideosByViews(r.from(), r.to(), limit);
        });
        List<VideoValue> videos = new ArrayList<>();
        for (VideoValueRow row : rows) {
            videos.add(new VideoValue(n(row.getVideoId()), cut(row.getTitle()), n(row.getValue())));
        }
        return new Outcome(new TopVideos(r.fromText(), r.toText(), r.zone(), metric, limit, videos), videos.size(),
                r.describe("metric=" + metric + ",limit=" + limit));
    }

    private Outcome videoStats(Range r) {
        List<AggRow> rows = read(() -> repo.videoStats(r.start(), r.end()));
        long size = 0;
        for (AggRow row : rows) {
            if ("file_size".equals(row.getDimension())) {
                size += n(row.getAmount());
            }
        }
        return new Outcome(new VideoStats(r.fromText(), r.toText(), r.zone(), single(rows, "new"),
                map(rows, "status"), map(rows, "visibility"), map(rows, "hls_status"), size), rows.size(),
                r.describe(null));
    }

    /** {@code r} is null for "newest of all time". */
    private Outcome recentVideos(Range r, int limit) {
        List<RecentVideoRow> rows = read(() -> r == null
                ? repo.recentVideos(limit)
                : repo.recentVideosBetween(r.start(), r.end(), limit));
        List<RecentVideo> videos = new ArrayList<>();
        for (RecentVideoRow row : rows) {
            videos.add(new RecentVideo(n(row.getVideoId()), cut(row.getTitle()), row.getCreatedAt(), row.getStatus(),
                    row.getVisibility(), row.getHlsStatus()));
        }
        String period = r == null ? "all time" : r.fromText() + " to " + r.toText();
        return new Outcome(new RecentVideos(period, VN.getId(), limit, videos), videos.size(),
                r == null ? "limit=" + limit : r.describe("limit=" + limit));
    }

    private Outcome jobRuns(Range r, String result) {
        List<JobRunRow> rows = read(() -> repo.jobRuns(r.start(), r.end(), result));
        Map<String, Map<String, Long>> runs = new LinkedHashMap<>();
        Map<String, String> failureAt = new LinkedHashMap<>();
        Map<String, String> failureError = new LinkedHashMap<>();
        for (JobRunRow row : rows) {
            runs.computeIfAbsent(row.getJobName(), k -> new LinkedHashMap<>()).put(row.getResult(), n(row.getRuns()));
            if ("FAILED".equals(row.getResult())) {
                failureAt.put(row.getJobName(), row.getLastAt());
                failureError.put(row.getJobName(), row.getLastError() == null ? null : cut(row.getLastError()));
            }
        }
        List<JobSummary> jobs = new ArrayList<>();
        runs.forEach((job, byResult) -> jobs.add(new JobSummary(job, byResult, failureAt.get(job), failureError.get(job))));
        return new Outcome(new JobRuns(r.fromText(), r.toText(), r.zone(), jobs), rows.size(),
                r.describe("result=" + (result == null ? "all" : result)));
    }

    private Outcome reportStats(Range r) {
        List<AggRow> rows = read(() -> repo.reportStats(r.start(), r.end()));
        Map<String, Long> byType = map(rows, "type");
        long total = byType.values().stream().mapToLong(Long::longValue).sum();
        return new Outcome(new ReportStats(r.fromText(), r.toText(), r.zone(), total, byType, map(rows, "status"),
                map(rows, "auto_label")), rows.size(), r.describe(null));
    }

    private Outcome commentModeration(Range r) {
        List<AggRow> rows = read(() -> repo.commentModeration(r.start(), r.end()));
        return new Outcome(new CommentModeration(r.fromText(), r.toText(), r.zone(), map(rows, "status"),
                map(rows, "removed_reason")), rows.size(), r.describe(null));
    }

    private Outcome aiChatUsage(Range r) {
        List<UsageRow> rows = read(() -> repo.aiChatUsage(r.from(), r.to()));
        long messages = 0;
        long in = 0;
        long out = 0;
        long micro = 0;
        long users = 0;
        long systemTokens = 0;
        long systemMicro = 0;
        for (UsageRow row : rows) {
            if ("system".equals(row.getDimension())) {
                systemTokens += n(row.getInputTokens()) + n(row.getOutputTokens());
                systemMicro += n(row.getCostMicroUsd());
            } else {
                messages += n(row.getMessages());
                in += n(row.getInputTokens());
                out += n(row.getOutputTokens());
                micro += n(row.getCostMicroUsd());
                users += n(row.getUsers());
            }
        }
        return new Outcome(new AiChatUsage(r.fromText(), r.toText(), r.zone(), messages, in, out, micro / 1_000_000.0,
                users, systemTokens, systemMicro / 1_000_000.0), rows.size(), r.describe(null));
    }

    // ---- argument parsing ----------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseArgs(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            Object parsed = mapper.readValue(json, Map.class);
            return parsed == null ? Map.of() : (Map<String, Object>) parsed;
        } catch (RuntimeException e) {
            throw new ToolError("invalid_argument");
        }
    }

    private Range range(Map<String, Object> args) {
        LocalDate today = LocalDate.now(clock.withZone(VN));
        LocalDate to = date(args.get("to"), today);
        LocalDate from = date(args.get("from"), args.get("from") == null ? to.minusDays(DEFAULT_RANGE_DAYS - 1L) : null);
        if (from.isAfter(to) || ChronoUnit.DAYS.between(from, to) + 1 > MAX_RANGE_DAYS) {
            throw new ToolError("invalid_range");
        }
        return new Range(from, to);
    }

    private static LocalDate date(Object value, LocalDate fallback) {
        if (value == null) {
            return fallback;
        }
        if (!(value instanceof String text) || !DATE.matcher(text).matches()) {
            throw new ToolError("invalid_date");
        }
        try {
            return LocalDate.parse(text);
        } catch (RuntimeException e) {
            throw new ToolError("invalid_date");
        }
    }

    private static String enumArg(Map<String, Object> args, String key, Set<String> allowed, String fallback,
                                  boolean upper) {
        Object value = args.get(key);
        if (value == null) {
            return fallback;
        }
        if (!(value instanceof String text)) {
            throw new ToolError("invalid_argument");
        }
        String normal = upper ? text.trim().toUpperCase(java.util.Locale.ROOT) : text.trim().toLowerCase(java.util.Locale.ROOT);
        if (!allowed.contains(normal)) {
            throw new ToolError("invalid_argument");
        }
        return normal;
    }

    private static String payType(Map<String, Object> args) {
        Object value = args.get("type");
        if (value == null || (value instanceof String s && "all".equalsIgnoreCase(s.trim()))) {
            return null;
        }
        return enumArg(args, "type", PAY_TYPES, null, true);
    }

    private static String jobResult(Map<String, Object> args) {
        return enumArg(args, "result", JOB_RESULTS, null, true);
    }

    private static int limit(Map<String, Object> args) {
        Object value = args.get("limit");
        if (value == null) {
            return DEFAULT_LIMIT;
        }
        if (!(value instanceof Integer || value instanceof Long)) {
            throw new ToolError("invalid_argument");
        }
        long limit = ((Number) value).longValue();
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new ToolError("invalid_argument");
        }
        return (int) limit;
    }

    // ---- helpers -------------------------------------------------------------------------------------------------

    private <T> T read(Supplier<T> query) {
        return tx.execute(status -> {
            repo.applyStatementTimeout();
            return query.get();
        });
    }

    private static long n(Long value) {
        return value == null ? 0 : value;
    }

    private static long single(List<AggRow> rows, String dimension) {
        long sum = 0;
        for (AggRow row : rows) {
            if (dimension.equals(row.getDimension())) {
                sum += n(row.getCount());
            }
        }
        return sum;
    }

    private static Map<String, Long> map(List<AggRow> rows, String dimension) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (AggRow row : rows) {
            if (dimension.equals(row.getDimension())) {
                out.merge(String.valueOf(row.getKey()), n(row.getCount()), Long::sum);
            }
        }
        return out;
    }

    private static String cut(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= MAX_TEXT ? text : text.substring(0, MAX_TEXT);
    }

    /** Validated period: Vietnam calendar days, both inclusive. */
    private record Range(LocalDate from, LocalDate to) {
        OffsetDateTime start() {
            return from.atStartOfDay(VN).toOffsetDateTime();
        }

        OffsetDateTime end() {
            return to.plusDays(1).atStartOfDay(VN).toOffsetDateTime();
        }

        String fromText() {
            return from.toString();
        }

        String toText() {
            return to.toString();
        }

        String zone() {
            return VN.getId();
        }

        String describe(String extra) {
            String base = "from=" + from + ",to=" + to;
            return extra == null ? base : base + "," + extra;
        }
    }

    private record Outcome(Object payload, int rows, String args) {
    }

    private static final class ToolError extends RuntimeException {
        private final String code;

        ToolError(String code) {
            super(code, null, false, false);
            this.code = code;
        }
    }
}
