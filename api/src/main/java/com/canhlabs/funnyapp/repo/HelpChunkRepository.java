package com.canhlabs.funnyapp.repo;

import com.canhlabs.funnyapp.entity.HelpChunk;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;

/** Sync and vector search queries for the help docs table (plan-ai-help-docs D4). The vector is passed as text. */
public interface HelpChunkRepository extends JpaRepository<HelpChunk, Long> {

    /** Identity and version of a stored chunk. */
    interface KeyRow {
        Long getId();

        String getSource();

        String getHeading();

        Integer getPart();

        String getTextHash();

        String getModel();

        String getAudience();
    }

    /** One search hit with its cosine distance to the query. */
    interface NearestRow {
        String getSource();

        String getHeading();

        String getTitle();

        String getContent();

        Double getDistance();
    }

    @Query(value = """
            SELECT c.id AS "id", c.source AS "source", c.heading AS "heading", c.part AS "part",
                   c.text_hash AS "textHash", c.model AS "model", c.audience AS "audience"
              FROM help_chunks c
            """, nativeQuery = true)
    List<KeyRow> listKeys();

    @Modifying
    @Transactional
    @Query(value = """
            INSERT INTO help_chunks (source, heading, part, audience, title, content, text_hash, model, embedding, updated_at)
            VALUES (:source, :heading, :part, :audience, :title, :content, :hash, :model, CAST(:vec AS vector), now())
            ON CONFLICT (source, heading, part) DO UPDATE
               SET audience = EXCLUDED.audience, title = EXCLUDED.title, content = EXCLUDED.content,
                   text_hash = EXCLUDED.text_hash, model = EXCLUDED.model, embedding = EXCLUDED.embedding,
                   updated_at = now()
            """, nativeQuery = true)
    int upsert(@Param("source") String source, @Param("heading") String heading, @Param("part") int part,
               @Param("audience") String audience, @Param("title") String title, @Param("content") String content,
               @Param("hash") String hash, @Param("model") String model, @Param("vec") String vec);

    @Modifying
    @Transactional
    @Query(value = "DELETE FROM help_chunks WHERE id IN (:ids)", nativeQuery = true)
    int deleteByIds(@Param("ids") Collection<Long> ids);

    @Query(value = """
            SELECT c.source AS "source", c.heading AS "heading", c.title AS "title", c.content AS "content",
                   c.embedding <=> CAST(:vec AS vector) AS "distance"
              FROM help_chunks c
             WHERE c.model = :model AND c.audience IN (:audiences)
             ORDER BY c.embedding <=> CAST(:vec AS vector)
             LIMIT :limit
            """, nativeQuery = true)
    List<NearestRow> nearest(@Param("vec") String vec, @Param("model") String model,
                             @Param("audiences") Collection<String> audiences, @Param("limit") int limit);
}
