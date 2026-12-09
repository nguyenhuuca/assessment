package com.canhlabs.funnyapp.repo;

import com.canhlabs.funnyapp.entity.VideoEmbedding;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Vector search and sync queries for AI Video Chat (ADR-0044). The vector is passed as text, e.g. {@code [0.1,0.2]}. */
public interface VideoEmbeddingRepository extends JpaRepository<VideoEmbedding, Long> {

    /** One search hit: a public video and its cosine distance to the query. */
    interface NearestRow {
        Long getVideoId();

        String getTitle();

        String getDescription();

        /** AI summary of the thumbnail, or null when none was written yet. */
        String getSummary();

        Double getDistance();
    }

    /** A video whose embedding is missing, made with another model, or built from older text. */
    interface StaleRow {
        Long getVideoId();

        String getTitle();

        String getDescription();

        String getSummary();

        String getTextHash();
    }

    @Query(value = """
            SELECT v.id AS "videoId", v.title AS "title", v.description AS "description", s.summary AS "summary",
                   e.embedding <=> CAST(:vec AS vector) AS "distance"
              FROM video_embeddings e
              JOIN video_sources v ON v.id = e.video_id
              LEFT JOIN video_ai_summaries s ON s.video_id = v.id
             WHERE e.model = :model AND v.status = 'PUBLISHED' AND v.visibility <> 'HIDDEN'
             ORDER BY e.embedding <=> CAST(:vec AS vector)
             LIMIT :limit
            """, nativeQuery = true)
    List<NearestRow> nearest(@Param("vec") String vec, @Param("model") String model, @Param("limit") int limit);

    @Modifying
    @Transactional
    @Query(value = """
            INSERT INTO video_embeddings (video_id, model, dimensions, text_hash, embedding, updated_at)
            VALUES (:videoId, :model, :dims, :hash, CAST(:vec AS vector), now())
            ON CONFLICT (video_id) DO UPDATE
               SET model = EXCLUDED.model, dimensions = EXCLUDED.dimensions, text_hash = EXCLUDED.text_hash,
                   embedding = EXCLUDED.embedding, updated_at = now()
            """, nativeQuery = true)
    int upsert(@Param("videoId") Long videoId, @Param("model") String model, @Param("dims") int dims,
               @Param("hash") String hash, @Param("vec") String vec);

    @Query(value = """
            SELECT v.id AS "videoId", v.title AS "title", v.description AS "description", s.summary AS "summary",
                   encode(sha256(convert_to(coalesce(v.title,'') || E'\\n' || coalesce(v.description,'') || E'\\n' || coalesce(s.summary,''),'UTF8')),'hex')
                       AS "textHash"
              FROM video_sources v
              LEFT JOIN video_embeddings e ON e.video_id = v.id
              LEFT JOIN video_ai_summaries s ON s.video_id = v.id
             WHERE e.video_id IS NULL
                OR e.model <> :model
                OR e.text_hash <> encode(sha256(convert_to(coalesce(v.title,'') || E'\\n' || coalesce(v.description,'') || E'\\n' || coalesce(s.summary,''),'UTF8')),'hex')
             ORDER BY v.id
             LIMIT :limit
            """, nativeQuery = true)
    List<StaleRow> findStale(@Param("model") String model, @Param("limit") int limit);
}
