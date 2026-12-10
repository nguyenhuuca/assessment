package com.canhlabs.funnyapp.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** Metadata of one help doc chunk; the vector column is written and searched only through native statements. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "help_chunks")
public class HelpChunk {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "source", nullable = false)
    private String source;

    @Column(name = "heading", nullable = false)
    private String heading;

    @Column(name = "part", nullable = false)
    private int part;

    @Column(name = "audience", nullable = false, length = 16)
    private String audience;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "content", nullable = false)
    private String content;

    @Column(name = "text_hash", nullable = false, length = 64)
    private String textHash;

    @Column(name = "model", nullable = false, length = 64)
    private String model;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
