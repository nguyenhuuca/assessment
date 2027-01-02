package com.canhlabs.funnyapp.repo;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** No database test harness in this project, so this checks the SQL text of the per-day view counts. */
class VideoViewDailyTest {

    private static String flat(String sql) {
        return sql.replaceAll("\\s+", " ");
    }

    @Test
    void migrationCreatesTheTableWithCascadeKeyIndexAndRollback() throws Exception {
        String sql = flat(new ClassPathResource("db/changelog/sql/202701020001-video-view-daily.sql")
                .getContentAsString(StandardCharsets.UTF_8));

        assertThat(sql)
                .contains("CREATE TABLE video_view_daily")
                .contains("video_id BIGINT NOT NULL REFERENCES video_sources (id) ON DELETE CASCADE")
                .contains("PRIMARY KEY (video_id, day)")
                .contains("ON video_view_daily (day)")
                .contains("--rollback DROP TABLE video_view_daily;");
    }

    @Test
    void upsertAddsToAnExistingDay() throws Exception {
        Method method = VideoSourceRepository.class.getMethod("addDailyViews", Long.class, LocalDate.class, long.class);
        Query query = method.getAnnotation(Query.class);

        assertThat(method.getAnnotation(Modifying.class)).isNotNull();
        assertThat(query.nativeQuery()).isTrue();
        assertThat(flat(query.value())).contains(
                "ON CONFLICT (video_id, day) DO UPDATE SET views = video_view_daily.views + EXCLUDED.views");
    }

    @Test
    void viewsRankingSumsInclusiveDaysOfVisibleVideos() throws Exception {
        String sql = flat(AdminAnalyticsRepository.class
                .getMethod("topVideosByViews", LocalDate.class, LocalDate.class, int.class)
                .getAnnotation(Query.class).value());

        assertThat(sql)
                .contains("sum(d.views)")
                .contains("d.day >= :fromDate AND d.day <= :toDate")
                .contains("v.status = 'PUBLISHED' AND v.visibility <> 'HIDDEN'")
                .contains("ORDER BY 3 DESC, v.id")
                .contains("LIMIT :limit");
    }
}
