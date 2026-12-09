package com.canhlabs.funnyapp.repo;

import com.canhlabs.funnyapp.entity.VideoSource;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Thumbnail summaries of {@code video_ai_summaries} (ADR-0044 amendment). Native SQL: the table has no entity. */
public interface VideoAiSummaryRepository extends Repository<VideoSource, Long> {

    /** A video whose summary is missing, written by another model or from another thumbnail. */
    interface MissingRow {
        Long getVideoId();

        String getTitle();

        String getThumbnailPath();
    }

    @Query(value = """
            SELECT v.id AS "videoId", v.title AS "title", v.thumbnail_path AS "thumbnailPath"
              FROM video_sources v
              LEFT JOIN video_ai_summaries s ON s.video_id = v.id
             WHERE v.thumbnail_path IS NOT NULL AND v.thumbnail_path <> ''
               AND (s.video_id IS NULL OR s.model <> :model OR s.thumbnail_ref <> v.thumbnail_path)
             ORDER BY v.id
             LIMIT :limit
            """, nativeQuery = true)
    List<MissingRow> findMissing(@Param("model") String model, @Param("limit") int limit);

    @Modifying
    @Transactional
    @Query(value = """
            INSERT INTO video_ai_summaries (video_id, summary, model, thumbnail_ref, updated_at)
            VALUES (:videoId, :summary, :model, :ref, now())
            ON CONFLICT (video_id) DO UPDATE
               SET summary = EXCLUDED.summary, model = EXCLUDED.model, thumbnail_ref = EXCLUDED.thumbnail_ref,
                   updated_at = now()
            """, nativeQuery = true)
    int upsert(@Param("videoId") Long videoId, @Param("summary") String summary, @Param("model") String model,
               @Param("ref") String thumbnailRef);

    @Modifying
    @Transactional
    @Query(value = "DELETE FROM video_ai_summaries WHERE video_id = :videoId", nativeQuery = true)
    int deleteByVideoId(@Param("videoId") Long videoId);
}
