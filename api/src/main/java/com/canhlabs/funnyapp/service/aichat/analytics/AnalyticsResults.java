package com.canhlabs.funnyapp.service.aichat.analytics;

import java.util.List;
import java.util.Map;

/**
 * Result shapes returned to the model (ADR-0045 Rule 2: aggregates only). A test scans every record here for field
 * names that could carry personal data, so add new fields with care.
 */
public final class AnalyticsResults {

    private AnalyticsResults() {
    }

    public record Bucket(String bucket, long count) {
    }

    public record RevenueBucket(String bucket, String type, long orders, long amountVnd) {
    }

    public record VideoValue(long videoId, String title, long value) {
    }

    /** {@code createdAt} is Vietnam time, {@code yyyy-MM-dd HH:mm}; null when unknown. */
    public record RecentVideo(long videoId, String title, String createdAt, String status, String visibility,
                              String hlsStatus) {
    }

    /** {@code period} is "all time" or "<from> to <to>". */
    public record RecentVideos(String period, String zone, int limit, List<RecentVideo> videos) {
    }

    public record JobSummary(String jobName, Map<String, Long> runsByResult, String lastFailureAt, String lastError) {
    }

    public record UserStats(String from, String to, String zone, String granularity, List<Bucket> signups,
                            long signupsTotal, Map<String, Long> byRole, Map<String, Long> byStatus,
                            long premiumActive, long locked, long deleted) {
    }

    public record ActiveUsers(String from, String to, String zone, long activeUsers) {
    }

    public record Revenue(String from, String to, String zone, String granularity, String type,
                          List<RevenueBucket> buckets, long totalAmountVnd, long totalOrders) {
    }

    public record OrderStats(String from, String to, String zone, Map<String, Map<String, Long>> ordersByTypeAndStatus,
                             long unmatchedTransactions, long unmatchedAmountVnd) {
    }

    public record TopVideos(String from, String to, String zone, String metric, int limit, List<VideoValue> videos) {
    }

    public record VideoStats(String from, String to, String zone, long newVideos, Map<String, Long> byStatus,
                             Map<String, Long> byVisibility, Map<String, Long> byHlsStatus, long totalFileSizeBytes) {
    }

    public record JobRuns(String from, String to, String zone, List<JobSummary> jobs) {
    }

    public record ReportStats(String from, String to, String zone, long total, Map<String, Long> byType,
                              Map<String, Long> byStatus, Map<String, Long> byAutoLabel) {
    }

    public record CommentModeration(String from, String to, String zone, Map<String, Long> byStatus,
                                    Map<String, Long> removedByReason) {
    }

    public record AiChatUsage(String from, String to, String zone, long messages, long inputTokens, long outputTokens,
                              double costUsd, long distinctUsers, long systemTokens, double systemCostUsd) {
    }
}
