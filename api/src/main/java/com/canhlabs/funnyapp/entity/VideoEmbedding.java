package com.canhlabs.funnyapp.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Metadata of one video embedding (ADR-0044). The vector column is never mapped: it is written and searched only
 * through native statements in VideoEmbeddingRepository.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "video_embeddings")
public class VideoEmbedding {

    @Id
    @Column(name = "video_id")
    private Long videoId;

    @Column(name = "model", nullable = false, length = 64)
    private String model;

    @Column(name = "dimensions", nullable = false)
    private int dimensions;

    @Column(name = "text_hash", nullable = false, length = 64)
    private String textHash;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
