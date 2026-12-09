package com.canhlabs.funnyapp.repo;

import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.entity.VideoEmbedding;
import com.canhlabs.funnyapp.utils.AppConstant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.jpa.repository.Query;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/** Checks the AI chat SQL files, the native query text and the config defaults; no database harness exists. */
class AiChatSchemaTest {

    private static final String DIR = "db/changelog/sql/";
    private static String embeddings;
    private static String usage;
    private static String job;

    @BeforeAll
    static void load() throws Exception {
        embeddings = read("202612080001-ai-chat-embeddings.sql");
        usage = read("202612080002-ai-chat-usage.sql");
        job = read("202612080003-ai-chat-embedding-job.sql");
    }

    private static String read(String name) throws Exception {
        return new ClassPathResource(DIR + name).getContentAsString(StandardCharsets.UTF_8).replaceAll("\\s+", " ");
    }

    private static String query(Class<?> repo, String method) {
        Method m = Arrays.stream(repo.getDeclaredMethods()).filter(x -> x.getName().equals(method)).findFirst().orElseThrow();
        return m.getAnnotation(Query.class).value().replaceAll("\\s+", " ");
    }

    @Test
    void embeddingsMigration_createsExtensionTableCascadeAndHnsw() {
        assertThat(embeddings).contains("CREATE EXTENSION IF NOT EXISTS vector;");
        assertThat(embeddings).contains("video_id BIGINT PRIMARY KEY REFERENCES video_sources (id) ON DELETE CASCADE");
        assertThat(embeddings).contains("embedding vector(1536) NOT NULL");
        assertThat(embeddings).contains("USING hnsw (embedding vector_cosine_ops);");
    }

    @Test
    void usageMigration_hasCompositeKeyAndDateIndex() {
        assertThat(usage).contains("PRIMARY KEY (user_id, usage_date)");
        assertThat(usage).contains("cost_micro_usd BIGINT NOT NULL DEFAULT 0");
        assertThat(usage).contains("CREATE INDEX idx_ai_chat_usage_date ON ai_chat_usage (usage_date);");
    }

    @Test
    void jobMigration_insertsDisabledSyncJob() {
        assertThat(job).contains("('ai-chat-embedding-sync', '0 */30 * * * *', 'Asia/Ho_Chi_Minh', FALSE,");
    }

    @Test
    void nearest_filtersPublicVideosAndOrdersByCosineWithCast() {
        String q = query(VideoEmbeddingRepository.class, "nearest");
        assertThat(q).contains("v.status = 'PUBLISHED' AND v.visibility <> 'HIDDEN'");
        assertThat(q).contains("e.model = :model");
        assertThat(q).contains("ORDER BY e.embedding <=> CAST(:vec AS vector)");
        assertThat(q).contains("LIMIT :limit");
    }

    @Test
    void upsert_castsVectorAndResolvesConflictOnPrimaryKey() {
        String q = query(VideoEmbeddingRepository.class, "upsert");
        assertThat(q).contains("CAST(:vec AS vector)").contains("ON CONFLICT (video_id) DO UPDATE");
    }

    @Test
    void findStale_coversMissingModelAndHashChange() {
        String q = query(VideoEmbeddingRepository.class, "findStale");
        assertThat(q).contains("e.video_id IS NULL").contains("e.model <> :model");
        assertThat(q).contains("e.text_hash <> encode(sha256(convert_to(coalesce(v.title,'') || E'\\n' "
                + "|| coalesce(v.description,'') || E'\\n' || coalesce(s.summary,''),'UTF8')),'hex')");
        assertThat(q).contains("LEFT JOIN video_ai_summaries s ON s.video_id = v.id");
    }

    @Test
    void nearest_returnsTheThumbnailSummary() {
        String q = query(VideoEmbeddingRepository.class, "nearest");
        assertThat(q).contains("s.summary AS \"summary\"").contains("LEFT JOIN video_ai_summaries s ON s.video_id = v.id");
    }

    @Test
    void summaries_findMissingCoversModelAndThumbnailChange_andUpsertIsAtomic() {
        String q = query(VideoAiSummaryRepository.class, "findMissing");
        assertThat(q).contains("s.video_id IS NULL OR s.model <> :model OR s.thumbnail_ref <> v.thumbnail_path")
                .contains("v.thumbnail_path IS NOT NULL").contains("LIMIT :limit");
        assertThat(query(VideoAiSummaryRepository.class, "upsert")).contains("ON CONFLICT (video_id) DO UPDATE");
    }

    @Test
    void usageIncrement_isAtomicUpsert() {
        String q = query(AiChatUsageRepository.class, "increment");
        assertThat(q).contains("ON CONFLICT (user_id, usage_date) DO UPDATE");
        assertThat(q).contains("messages = ai_chat_usage.messages + EXCLUDED.messages");
        assertThat(q).contains("cost_micro_usd = ai_chat_usage.cost_micro_usd + EXCLUDED.cost_micro_usd");
        assertThat(query(AiChatUsageRepository.class, "monthCostMicroUsd")).contains("usage_date >= :fromDate");
    }

    @Test
    void embeddingEntity_doesNotMapTheVector() {
        assertThat(Arrays.stream(VideoEmbedding.class.getDeclaredFields()).map(f -> f.getName()))
                .doesNotContain("embedding");
    }

    @Test
    void config_defaultsAndFlagKey() {
        AppProperties.AiChat c = new AppProperties().getAiChat();
        assertThat(c.isEnabled()).isFalse();
        assertThat(c.getEmbeddingModel()).isEqualTo("text-embedding-3-small");
        assertThat(c.getDimensions()).isEqualTo(1536);
        assertThat(c.getTopK()).isEqualTo(10);
        assertThat(c.getMaxSuggestions()).isEqualTo(5);
        assertThat(c.getDailyLimit()).isEqualTo(20);
        assertThat(c.getMonthlyBudgetUsd()).isEqualTo(10);
        assertThat(c.getMaxStreams()).isEqualTo(8);
        assertThat(c.getFirstTokenTimeout()).isEqualTo(Duration.ofSeconds(20));
        assertThat(c.getTotalTimeout()).isEqualTo(Duration.ofSeconds(60));
        assertThat(AppConstant.Flags.AI_VIDEO_CHAT).isEqualTo("ai_video_chat_enabled");
    }
}
