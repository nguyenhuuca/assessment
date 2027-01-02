package com.canhlabs.funnyapp.repo;

import com.canhlabs.funnyapp.entity.VideoSource;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Aggregate-only queries behind the AI admin analytics tools (ADR-0045, spec-ai-admin-analytics FR-4). One native query
 * per tool, bounded by {@code [from, to)} timestamps computed from Vietnam dates. No query selects an email, a name, a
 * donor message, an IP or a token. The one non-aggregate list is {@code recent_videos} (video rows, no person). Buckets are cut in Asia/Ho_Chi_Minh time. Naive {@code timestamp} columns are cast
 * to {@code timestamptz} with the session zone before bucketing, so both column types give the same buckets.
 * Native SQL: most tables have no entity.
 */
public interface AdminAnalyticsRepository extends Repository<VideoSource, Long> {

    /** Generic aggregate row: a dimension, a key inside it, a count and an amount (sum), never a person. */
    interface AggRow {
        String getDimension();

        String getKey();

        Long getCount();

        Long getAmount();
    }

    /** One video with a metric value. */
    interface VideoValueRow {
        Long getVideoId();

        String getTitle();

        Long getValue();
    }

    /** One video in upload order; {@code createdAt} is already Vietnam-time text. */
    interface RecentVideoRow {
        Long getVideoId();

        String getTitle();

        String getCreatedAt();

        String getStatus();

        String getVisibility();

        String getHlsStatus();
    }

    /** Runs of one job with one result inside the range. */
    interface JobRunRow {
        String getJobName();

        String getResult();

        Long getRuns();

        String getLastAt();

        String getLastError();
    }

    /** AI chat usage, split into real users and the system row (user_id 0). */
    interface UsageRow {
        String getDimension();

        Long getMessages();

        Long getInputTokens();

        Long getOutputTokens();

        Long getCostMicroUsd();

        Long getUsers();
    }

    /** Applies the 2 s statement timeout to the current transaction only. Call first inside the read-only transaction. */
    @Query(value = "SELECT set_config('statement_timeout', '2s', true)", nativeQuery = true)
    String applyStatementTimeout();

    @Query(value = """
            SELECT 'signup' AS "dimension",
                   to_char(date_trunc(CAST(:gran AS text), CAST(u.created_at AS timestamptz) AT TIME ZONE 'Asia/Ho_Chi_Minh'), 'YYYY-MM-DD') AS "key",
                   count(*) AS "count", 0 AS "amount"
              FROM users u
             WHERE u.created_at >= :from AND u.created_at < :to
             GROUP BY 2
            UNION ALL
            SELECT 'role', u.role, count(*), 0 FROM users u WHERE u.deleted_at IS NULL GROUP BY u.role
            UNION ALL
            SELECT 'status', u.status, count(*), 0 FROM users u WHERE u.deleted_at IS NULL GROUP BY u.status
            UNION ALL
            SELECT 'premium_active', 'all', count(*), 0 FROM users u WHERE u.premium_until > now()
            UNION ALL
            SELECT 'locked', 'all', count(*), 0 FROM users u WHERE u.locked_until > now()
            UNION ALL
            SELECT 'deleted', 'all', count(*), 0 FROM users u WHERE u.deleted_at IS NOT NULL
            ORDER BY 1, 2
            """, nativeQuery = true)
    List<AggRow> userStats(@Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to,
                           @Param("gran") String granularity);

    @Query(value = """
            SELECT count(*) AS "count" FROM (
                SELECT CAST(w.user_id AS text) AS uid FROM watch_history w
                 WHERE w.watched_at >= :from AND w.watched_at < :to
                UNION
                SELECT CAST(r.user_id AS text) FROM video_reactions r
                 WHERE r.updated_at >= :from AND r.updated_at < :to
                UNION
                SELECT c.user_id FROM video_comments c
                 WHERE c.created_at >= :from AND c.created_at < :to
                   AND c.guest_name IS NULL AND c.user_id ~ '^[0-9]+$'
            ) active
            """, nativeQuery = true)
    long activeUsers(@Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to);

    @Query(value = """
            SELECT to_char(date_trunc(CAST(:gran AS text), CAST(o.paid_at AS timestamptz) AT TIME ZONE 'Asia/Ho_Chi_Minh'), 'YYYY-MM-DD') AS "dimension",
                   o.type AS "key", count(*) AS "count", COALESCE(sum(o.paid_amount), 0) AS "amount"
              FROM payment_orders o
             WHERE o.paid_at >= :from AND o.paid_at < :to
               AND (CAST(:type AS text) IS NULL OR o.type = CAST(:type AS text))
             GROUP BY 1, 2
             ORDER BY 1, 2
            """, nativeQuery = true)
    List<AggRow> revenue(@Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to,
                         @Param("gran") String granularity, @Param("type") String type);

    @Query(value = """
            SELECT o.type AS "dimension", o.status AS "key", count(*) AS "count", COALESCE(sum(o.paid_amount), 0) AS "amount"
              FROM payment_orders o
             WHERE o.created_at >= :from AND o.created_at < :to
             GROUP BY 1, 2
            UNION ALL
            SELECT 'UNMATCHED_TX', 'all', count(*), COALESCE(sum(t.amount), 0)
              FROM payment_transactions t
             WHERE t.match_status = 'UNMATCHED' AND t.received_at >= :from AND t.received_at < :to
            ORDER BY 1, 2
            """, nativeQuery = true)
    List<AggRow> orderStats(@Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to);

    @Query(value = """
            SELECT v.id AS "videoId", v.title AS "title", count(DISTINCT w.user_id) AS "value"
              FROM watch_history w
              JOIN video_sources v ON v.id = w.video_id
             WHERE w.watched_at >= :from AND w.watched_at < :to
               AND v.status = 'PUBLISHED' AND v.visibility <> 'HIDDEN'
             GROUP BY v.id, v.title
             ORDER BY 3 DESC, v.id
             LIMIT :limit
            """, nativeQuery = true)
    List<VideoValueRow> topVideosByViewers(@Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to,
                                           @Param("limit") int limit);

    @Query(value = """
            SELECT v.id AS "videoId", v.title AS "title", COALESCE(sum(w.position_sec), 0) AS "value"
              FROM watch_history w
              JOIN video_sources v ON v.id = w.video_id
             WHERE w.watched_at >= :from AND w.watched_at < :to
               AND v.status = 'PUBLISHED' AND v.visibility <> 'HIDDEN'
             GROUP BY v.id, v.title
             ORDER BY 3 DESC, v.id
             LIMIT :limit
            """, nativeQuery = true)
    List<VideoValueRow> topVideosByWatchTime(@Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to,
                                             @Param("limit") int limit);

    @Query(value = """
            SELECT v.id AS "videoId", v.title AS "title", count(*) AS "value"
              FROM video_reactions r
              JOIN video_sources v ON v.id = r.video_id
             WHERE r.reaction = 'LIKE' AND r.updated_at >= :from AND r.updated_at < :to
               AND v.status = 'PUBLISHED' AND v.visibility <> 'HIDDEN'
             GROUP BY v.id, v.title
             ORDER BY 3 DESC, v.id
             LIMIT :limit
            """, nativeQuery = true)
    List<VideoValueRow> topVideosByLikes(@Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to,
                                         @Param("limit") int limit);

    @Query(value = """
            SELECT v.id AS "videoId", v.title AS "title", count(*) AS "value"
              FROM video_comments c
              JOIN video_sources v ON CAST(v.id AS text) = c.video_id
             WHERE c.status = 'VISIBLE' AND c.created_at >= :from AND c.created_at < :to
               AND v.status = 'PUBLISHED' AND v.visibility <> 'HIDDEN'
             GROUP BY v.id, v.title
             ORDER BY 3 DESC, v.id
             LIMIT :limit
            """, nativeQuery = true)
    List<VideoValueRow> topVideosByComments(@Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to,
                                            @Param("limit") int limit);

    /** Real views (anonymous included) per Vietnam day, both dates inclusive. */
    @Query(value = """
            SELECT v.id AS "videoId", v.title AS "title", CAST(sum(d.views) AS bigint) AS "value"
              FROM video_view_daily d
              JOIN video_sources v ON v.id = d.video_id
             WHERE d.day >= :fromDate AND d.day <= :toDate
               AND v.status = 'PUBLISHED' AND v.visibility <> 'HIDDEN'
             GROUP BY v.id, v.title
             ORDER BY 3 DESC, v.id
             LIMIT :limit
            """, nativeQuery = true)
    List<VideoValueRow> topVideosByViews(@Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate,
                                         @Param("limit") int limit);

    /** All-time view counter: the range is ignored, so it takes only a limit. */
    @Query(value = """
            SELECT v.id AS "videoId", v.title AS "title", v.view_count AS "value"
              FROM video_sources v
             WHERE v.status = 'PUBLISHED' AND v.visibility <> 'HIDDEN'
             ORDER BY 3 DESC, v.id
             LIMIT :limit
            """, nativeQuery = true)
    List<VideoValueRow> topVideosByViewsAllTime(@Param("limit") int limit);

    @Query(value = """
            SELECT 'new' AS "dimension", 'all' AS "key", count(*) AS "count", 0 AS "amount"
              FROM video_sources v WHERE v.created_at >= :from AND v.created_at < :to
            UNION ALL
            SELECT 'status', v.status, count(*), 0 FROM video_sources v GROUP BY v.status
            UNION ALL
            SELECT 'visibility', v.visibility, count(*), 0 FROM video_sources v GROUP BY v.visibility
            UNION ALL
            SELECT 'hls_status', v.hls_status, count(*), 0 FROM video_sources v GROUP BY v.hls_status
            UNION ALL
            SELECT 'file_size', 'all', count(*), COALESCE(sum(v.file_size), 0) FROM video_sources v
            ORDER BY 1, 2
            """, nativeQuery = true)
    List<AggRow> videoStats(@Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to);

    /** Newest videos of all time, every status and visibility (admin view): no range, only a limit. */
    @Query(value = """
            SELECT v.id AS "videoId", v.title AS "title",
                   to_char(CAST(v.created_at AS timestamptz) AT TIME ZONE 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD HH24:MI') AS "createdAt",
                   v.status AS "status", v.visibility AS "visibility", v.hls_status AS "hlsStatus"
              FROM video_sources v
             ORDER BY v.created_at DESC NULLS LAST, v.id DESC
             LIMIT :limit
            """, nativeQuery = true)
    List<RecentVideoRow> recentVideos(@Param("limit") int limit);

    @Query(value = """
            SELECT v.id AS "videoId", v.title AS "title",
                   to_char(CAST(v.created_at AS timestamptz) AT TIME ZONE 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD HH24:MI') AS "createdAt",
                   v.status AS "status", v.visibility AS "visibility", v.hls_status AS "hlsStatus"
              FROM video_sources v
             WHERE v.created_at >= :from AND v.created_at < :to
             ORDER BY v.created_at DESC NULLS LAST, v.id DESC
             LIMIT :limit
            """, nativeQuery = true)
    List<RecentVideoRow> recentVideosBetween(@Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to,
                                             @Param("limit") int limit);

    @Query(value = """
            SELECT j.job_name AS "jobName", j.result AS "result", count(*) AS "runs",
                   to_char(max(j.started_at) AT TIME ZONE 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD"T"HH24:MI:SS') AS "lastAt",
                   left((array_agg(j.error ORDER BY j.started_at DESC) FILTER (WHERE j.error IS NOT NULL))[1], 200) AS "lastError"
              FROM job_run j
             WHERE j.started_at >= :from AND j.started_at < :to
               AND (CAST(:result AS text) IS NULL OR j.result = CAST(:result AS text))
             GROUP BY j.job_name, j.result
             ORDER BY 1, 2
            """, nativeQuery = true)
    List<JobRunRow> jobRuns(@Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to,
                            @Param("result") String result);

    @Query(value = """
            SELECT 'type' AS "dimension", r.type AS "key", count(*) AS "count", 0 AS "amount"
              FROM app_report r WHERE r.created_at >= :from AND r.created_at < :to GROUP BY r.type
            UNION ALL
            SELECT 'status', r.status, count(*), 0
              FROM app_report r WHERE r.created_at >= :from AND r.created_at < :to GROUP BY r.status
            UNION ALL
            SELECT 'auto_label', COALESCE(r.auto_label, 'NONE'), count(*), 0
              FROM app_report r WHERE r.created_at >= :from AND r.created_at < :to GROUP BY 2
            ORDER BY 1, 2
            """, nativeQuery = true)
    List<AggRow> reportStats(@Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to);

    @Query(value = """
            SELECT 'status' AS "dimension", c.status AS "key", count(*) AS "count", 0 AS "amount"
              FROM video_comments c WHERE c.created_at >= :from AND c.created_at < :to GROUP BY c.status
            UNION ALL
            SELECT 'removed_reason', COALESCE(c.moderation_reason, 'NONE'), count(*), 0
              FROM video_comments c
             WHERE c.status = 'REMOVED' AND c.created_at >= :from AND c.created_at < :to GROUP BY 2
            ORDER BY 1, 2
            """, nativeQuery = true)
    List<AggRow> commentModeration(@Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to);

    /** Dates are Vietnam calendar days, both inclusive ({@code usage_date} is a DATE). */
    @Query(value = """
            SELECT CASE WHEN u.user_id = 0 THEN 'system' ELSE 'users' END AS "dimension",
                   COALESCE(sum(u.messages), 0) AS "messages",
                   COALESCE(sum(u.input_tokens), 0) AS "inputTokens",
                   COALESCE(sum(u.output_tokens), 0) AS "outputTokens",
                   COALESCE(sum(u.cost_micro_usd), 0) AS "costMicroUsd",
                   count(DISTINCT u.user_id) AS "users"
              FROM ai_chat_usage u
             WHERE u.usage_date >= :fromDate AND u.usage_date <= :toDate
             GROUP BY 1
             ORDER BY 1
            """, nativeQuery = true)
    List<UsageRow> aiChatUsage(@Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate);
}
