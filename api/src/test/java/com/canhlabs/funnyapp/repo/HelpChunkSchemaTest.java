package com.canhlabs.funnyapp.repo;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.jpa.repository.Query;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/** Checks the help_chunks migration and the native query text; no database harness exists. */
class HelpChunkSchemaTest {

    private static String query(String method) {
        Method m = Arrays.stream(HelpChunkRepository.class.getDeclaredMethods()).filter(x -> x.getName().equals(method))
                .findFirst().orElseThrow();
        return m.getAnnotation(Query.class).value().replaceAll("\\s+", " ");
    }

    @Test
    void migration_createsTableWithKeyAudienceCheckAndIndexes() throws Exception {
        String sql = new ClassPathResource("db/changelog/sql/202612100002-help-chunks.sql")
                .getContentAsString(StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        assertThat(sql).contains("CREATE TABLE help_chunks").contains("id BIGSERIAL PRIMARY KEY")
                .contains("source VARCHAR(255) NOT NULL").contains("part INT NOT NULL")
                .contains("CHECK (audience IN ('all', 'admin'))").contains("text_hash CHAR(64) NOT NULL")
                .contains("embedding vector(1536) NOT NULL").contains("UNIQUE (source, heading, part)")
                .contains("USING hnsw (embedding vector_cosine_ops);")
                .contains("CREATE INDEX idx_help_chunks_audience ON help_chunks (audience);");
    }

    @Test
    void upsert_castsVectorAndResolvesConflictOnKey() {
        assertThat(query("upsert")).contains("CAST(:vec AS vector)").contains("ON CONFLICT (source, heading, part) DO UPDATE");
    }

    @Test
    void nearest_filtersAudienceAndModelAndOrdersByCosine() {
        String q = query("nearest");
        assertThat(q).contains("c.audience IN (:audiences)").contains("c.model = :model")
                .contains("ORDER BY c.embedding <=> CAST(:vec AS vector)").contains("LIMIT :limit")
                .contains("c.content AS \"content\"").contains("AS \"distance\"");
    }

    @Test
    void listAndDelete() {
        assertThat(query("listKeys")).contains("c.text_hash AS \"textHash\"").contains("FROM help_chunks c");
        assertThat(query("deleteByIds")).isEqualTo("DELETE FROM help_chunks WHERE id IN (:ids)");
    }
}
