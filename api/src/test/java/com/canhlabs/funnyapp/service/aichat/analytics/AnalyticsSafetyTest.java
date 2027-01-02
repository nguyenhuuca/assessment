package com.canhlabs.funnyapp.service.aichat.analytics;

import com.canhlabs.funnyapp.repo.AdminAnalyticsRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AnalyticsSafetyTest {

    private static final Set<String> FORBIDDEN = Set.of("email", "username", "user_name", "name", "donor", "donorname",
            "message", "ip", "token", "password", "secret", "guestname", "content", "description");

    @Test
    void noResultRecordHasAFieldThatCouldCarryPersonalData() {
        List<String> bad = new ArrayList<>();
        int records = 0;
        for (Class<?> type : AnalyticsResults.class.getDeclaredClasses()) {
            if (!type.isRecord()) {
                continue;
            }
            records++;
            for (RecordComponent component : type.getRecordComponents()) {
                String field = component.getName().toLowerCase();
                boolean allowed = field.equals("jobname") || field.equals("title");
                boolean hit = FORBIDDEN.contains(field) || field.endsWith("email") || field.endsWith("ipaddress")
                        || field.contains("token") && !field.endsWith("tokens") || field.contains("password")
                        || field.contains("secret");
                if (hit && !allowed) {
                    bad.add(type.getSimpleName() + "." + component.getName());
                }
            }
        }
        assertThat(records).isGreaterThanOrEqualTo(12);
        assertThat(bad).isEmpty();
    }

    @Test
    void catalogHasElevenToolsWithValidSchemas() {
        List<Map<String, Object>> tools = AnalyticsToolCatalog.tools();

        assertThat(tools).hasSize(11);
        List<String> names = new ArrayList<>();
        for (Map<String, Object> tool : tools) {
            assertThat(tool.get("type")).isEqualTo("function");
            @SuppressWarnings("unchecked")
            Map<String, Object> function = (Map<String, Object>) tool.get("function");
            names.add((String) function.get("name"));
            assertThat((String) function.get("description")).hasSizeGreaterThan(40);
            @SuppressWarnings("unchecked")
            Map<String, Object> parameters = (Map<String, Object>) function.get("parameters");
            assertThat(parameters.get("type")).isEqualTo("object");
            assertThat(parameters.get("properties")).isInstanceOf(Map.class);
            assertThat(((Map<?, ?>) parameters.get("properties")).containsKey("from")).isTrue();
        }
        assertThat(names).containsExactlyInAnyOrderElementsOf(AdminAnalyticsTools.TOOL_NAMES);
    }

    @Test
    void topVideosSchemaMentionsWatchHistoryAndLimitBounds() {
        @SuppressWarnings("unchecked")
        Map<String, Object> function = (Map<String, Object>) AnalyticsToolCatalog.tools().stream()
                .filter(t -> ((Map<?, ?>) t.get("function")).get("name").equals("top_videos")).findFirst().orElseThrow()
                .get("function");
        assertThat((String) function.get("description")).contains("watch history");
        @SuppressWarnings("unchecked")
        Map<String, Object> props = (Map<String, Object>) ((Map<String, Object>) function.get("parameters")).get("properties");
        @SuppressWarnings("unchecked")
        Map<String, Object> limit = (Map<String, Object>) props.get("limit");
        assertThat(limit.get("maximum")).isEqualTo(20);
    }

    @Test
    @SuppressWarnings("unchecked")
    void topVideosToolTellsViewsFromSignedInViewersAndDefaultsToViews() {
        Map<String, Object> function = AnalyticsToolCatalog.tools().stream()
                .map(t -> (Map<String, Object>) t.get("function"))
                .filter(f -> f.get("name").equals("top_videos")).findFirst().orElseThrow();
        assertThat((String) function.get("description")).contains(
                "views = real views in the period, by all visitors including anonymous",
                "recorded only from 2027-01-02",
                "views_all_time = the video's all-time view counter",
                "viewers = distinct SIGNED-IN users",
                "\"video c\u00f3 l\u01b0\u1ee3t xem nhi\u1ec1u nh\u1ea5t\", \"most viewed this week\" -> views;",
                "\"xem nhi\u1ec1u nh\u1ea5t t\u1eeb tr\u01b0\u1edbc \u0111\u1ebfn nay\" -> views_all_time");
        Map<String, Object> props = (Map<String, Object>) ((Map<String, Object>) function.get("parameters"))
                .get("properties");
        Map<String, Object> metric = (Map<String, Object>) props.get("metric");
        assertThat((String) metric.get("description")).contains("default views");
        assertThat((List<String>) metric.get("enum"))
                .containsExactly("views", "viewers", "watch_time", "likes", "comments", "views_all_time");
    }

    @Test
    @SuppressWarnings("unchecked")
    void recentVideosToolTargetsNewestUploadsWithOptionalDatesAndLimit() {
        Map<String, Object> function = AnalyticsToolCatalog.tools().stream()
                .map(t -> (Map<String, Object>) t.get("function"))
                .filter(f -> f.get("name").equals("recent_videos")).findFirst().orElseThrow();
        assertThat((String) function.get("description"))
                .contains("newest", "video m\u1edbi upload g\u1ea7n nh\u1ea5t", "NOT limited to the last 30 days");
        Map<String, Object> parameters = (Map<String, Object>) function.get("parameters");
        Map<String, Object> props = (Map<String, Object>) parameters.get("properties");
        assertThat(props).containsOnlyKeys("from", "to", "limit");
        assertThat(parameters).doesNotContainKey("required");
        assertThat((Map<String, Object>) props.get("limit")).containsEntry("minimum", 1).containsEntry("maximum", 20);
    }

    @Test
    void recentVideosQueriesListAllVideosNewestFirstInVietnamTime() throws NoSuchMethodException {
        for (Method method : List.of(AdminAnalyticsRepository.class.getDeclaredMethod("recentVideos", int.class),
                AdminAnalyticsRepository.class.getDeclaredMethod("recentVideosBetween",
                        java.time.OffsetDateTime.class, java.time.OffsetDateTime.class, int.class))) {
            String sql = method.getAnnotation(Query.class).value();
            assertThat(sql).contains("AT TIME ZONE 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD HH24:MI'")
                    .contains("ORDER BY v.created_at DESC NULLS LAST, v.id DESC")
                    .doesNotContain("v.status =").doesNotContain("v.visibility <>");
        }
    }

    @Test
    void everyNativeQueryHasItsRangeFilterAndListsAreLimited() {
        int checked = 0;
        for (Method method : AdminAnalyticsRepository.class.getDeclaredMethods()) {
            Query query = method.getAnnotation(Query.class);
            if (query == null) {
                continue;
            }
            checked++;
            String sql = query.value();
            assertThat(query.nativeQuery()).as(method.getName()).isTrue();
            String name = method.getName();
            if (name.equals("applyStatementTimeout")) {
                assertThat(sql).contains("statement_timeout").contains("true)");
            } else if (name.equals("aiChatUsage") || name.equals("topVideosByViews")) {
                assertThat(sql).contains(":fromDate").contains(":toDate");
            } else if (name.equals("topVideosByViewsAllTime") || name.equals("recentVideos")) {
                assertThat(sql).doesNotContain(":from");
            } else {
                assertThat(sql).as(name).contains(":from").contains(":to");
            }
            if (name.startsWith("topVideos") || name.startsWith("recentVideos")) {
                assertThat(sql).as(name).contains("LIMIT :limit");
            }
            assertThat(sql.toLowerCase()).as(name).doesNotContain("user_name").doesNotContain("donor_name")
                    .doesNotContain("password").doesNotContain("mfa_secret").doesNotContain("guest_token")
                    .doesNotContain(" message").doesNotContain("content");
        }
        assertThat(checked).isEqualTo(18);
    }
}
