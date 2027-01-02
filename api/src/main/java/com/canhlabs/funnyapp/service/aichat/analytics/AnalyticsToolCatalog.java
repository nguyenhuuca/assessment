package com.canhlabs.funnyapp.service.aichat.analytics;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** OpenAI function-tool schemas for the admin analytics tools (spec-ai-admin-analytics FR-4). */
public final class AnalyticsToolCatalog {

    private static final String DATES = " Dates are yyyy-MM-dd in Vietnam time (Asia/Ho_Chi_Minh), inclusive; the "
            + "range is at most 366 days. Defaults to the last 30 days ending today.";

    private AnalyticsToolCatalog() {
    }

    /** The eleven tools, in a stable order. */
    public static List<Map<String, Object>> tools() {
        List<Map<String, Object>> tools = new ArrayList<>();
        tools.add(tool("user_stats", "New sign-ups per day/week/month in the period, plus current totals of users by "
                + "role and status, active Premium, locked and deleted accounts. Use for: \"how many new users in the "
                + "last 7 days\", \"user moi tuan nay\"." + DATES,
                props(dateProp("from"), dateProp("to"), enumProp("granularity", "Bucket size, default day.",
                        "day", "week", "month"))));
        tools.add(tool("active_users", "Count of distinct signed-in users with any watch, reaction or comment in the "
                + "period. Use for: \"how many active users this month\", \"bao nhieu nguoi dung hoat dong\"." + DATES,
                props(dateProp("from"), dateProp("to"))));
        tools.add(tool("revenue", "Paid money in VND and number of paid orders per day/week/month, by order type "
                + "(DONATION or PREMIUM), by payment time. Use for: \"donation revenue this month\", \"doanh thu "
                + "Premium thang truoc\"." + DATES,
                props(dateProp("from"), dateProp("to"),
                        enumProp("type", "Order type, default all.", "DONATION", "PREMIUM", "all"),
                        enumProp("granularity", "Bucket size, default day.", "day", "week", "month"))));
        tools.add(tool("order_stats", "Payment orders created in the period by type and status (PENDING, PAID, "
                + "UNDERPAID, EXPIRED, CANCELLED, RESOLVED) and the count and VND amount of unmatched incoming "
                + "transactions. Use for: \"how many orders expired\", \"don hang cho thanh toan\"." + DATES,
                props(dateProp("from"), dateProp("to"))));
        Map<String, Object> limit = new LinkedHashMap<>();
        limit.put("type", "integer");
        limit.put("minimum", 1);
        limit.put("maximum", 20);
        limit.put("description", "How many videos to return, default 10.");
        tools.add(tool("top_videos", "Top videos by a metric. views = real views in the period, by all visitors "
                + "including anonymous ones (recorded only from 2027-01-02; earlier days show nothing); views_all_time "
                + "= the video's all-time view counter (the date range is ignored); viewers = distinct SIGNED-IN users "
                + "who watched in the period, from watch history (people, not views); watch_time = total watched seconds "
                + "of signed-in users; likes and comments = received in the period. Returns video id, title and value. "
                + "Use for: \"video c\u00f3 l\u01b0\u1ee3t xem nhi\u1ec1u nh\u1ea5t\", \"most viewed this week\" -> views; "
                + "\"xem nhi\u1ec1u nh\u1ea5t t\u1eeb tr\u01b0\u1edbc \u0111\u1ebfn nay\" -> views_all_time; \"top 5 videos this week by likes\" "
                + "-> likes." + DATES,
                props(dateProp("from"), dateProp("to"),
                        enumProp("metric", "Ranking metric, default views.", "views", "viewers", "watch_time", "likes",
                                "comments", "views_all_time"),
                        entry("limit", limit))));
        tools.add(tool("video_stats", "Videos added in the period, and current totals by status, visibility, HLS "
                + "status and total file size in bytes. Use for: \"how many videos were uploaded\", \"tong dung luong "
                + "video\"." + DATES, props(dateProp("from"), dateProp("to"))));
        tools.add(tool("recent_videos", "The list of the newest (latest, most recently uploaded or added) videos, newest "
                + "first: id, title, upload date and time in Vietnam time, status, visibility and HLS status. Includes "
                + "hidden and unpublished videos. Use for: \"video m\u1edbi upload g\u1ea7n nh\u1ea5t\", \"video n\u00e0o v\u1eeba th\u00eam\", "
                + "\"video upload h\u00f4m nay\", \"what did I upload last\". Without from and to it returns the newest videos "
                + "of all time (it is NOT limited to the last 30 days), so leave both out unless the question names a day "
                + "or period. Dates are yyyy-MM-dd in Vietnam time (Asia/Ho_Chi_Minh), inclusive; a filtered range is at "
                + "most 366 days.", props(dateProp("from"), dateProp("to"), entry("limit", limit))));
        tools.add(tool("job_runs", "Scheduled job runs in the period per job: runs by result (SUCCESS, FAILED, "
                + "SKIPPED), time of the last failure and its error text. Use for: \"which jobs failed in the last "
                + "24h\", \"job loi\"." + DATES,
                props(dateProp("from"), dateProp("to"),
                        enumProp("result", "Only runs with this result; default all.", "SUCCESS", "FAILED",
                                "SKIPPED"))));
        tools.add(tool("report_stats", "In-app reports (bug, enhancement, issue) created in the period, counted by "
                + "type, status and auto label. Counts only, no titles. Use for: \"how many bug reports this week\"."
                + DATES, props(dateProp("from"), dateProp("to"))));
        tools.add(tool("comment_moderation", "Comments created in the period by status (VISIBLE, REMOVED, DELETED) "
                + "and removed comments by moderation reason. Use for: \"how many comments were removed\"." + DATES,
                props(dateProp("from"), dateProp("to"))));
        tools.add(tool("ai_chat_usage", "AI chat usage in the period: messages, input and output tokens, cost in USD, "
                + "distinct users, and the system (embedding and thumbnail summary) tokens and cost. Use for: \"how "
                + "much did the AI chat cost this month\", \"chi phi AI\"." + DATES,
                props(dateProp("from"), dateProp("to"))));
        return List.copyOf(tools);
    }

    private static Map<String, Object> tool(String name, String description, Map<String, Object> properties) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("type", "object");
        parameters.put("properties", properties);
        parameters.put("additionalProperties", false);
        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", name);
        function.put("description", description);
        function.put("parameters", parameters);
        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("function", function);
        return tool;
    }

    @SafeVarargs
    private static Map<String, Object> props(Map.Entry<String, Object>... entries) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : entries) {
            out.put(e.getKey(), e.getValue());
        }
        return out;
    }

    private static Map.Entry<String, Object> entry(String key, Object value) {
        return Map.entry(key, value);
    }

    private static Map.Entry<String, Object> dateProp(String name) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("type", "string");
        p.put("description", ("from".equals(name) ? "First day" : "Last day") + ", format yyyy-MM-dd.");
        p.put("pattern", "^\\d{4}-\\d{2}-\\d{2}$");
        return entry(name, p);
    }

    private static Map.Entry<String, Object> enumProp(String name, String description, String... values) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("type", "string");
        p.put("description", description);
        p.put("enum", List.of(values));
        return entry(name, p);
    }
}
