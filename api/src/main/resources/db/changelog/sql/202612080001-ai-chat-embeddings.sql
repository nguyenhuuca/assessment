-- AI Video Chat (ADR-0044): one embedding per video in a side table; video_sources stays unchanged.
-- Needs the pgvector extension (image pgvector/pgvector:pg17).
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE video_embeddings
(
    video_id   BIGINT       PRIMARY KEY REFERENCES video_sources (id) ON DELETE CASCADE,
    model      VARCHAR(64)  NOT NULL,
    dimensions INT          NOT NULL,
    text_hash  CHAR(64)     NOT NULL,
    embedding  vector(1536) NOT NULL,
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_video_embeddings_hnsw ON video_embeddings USING hnsw (embedding vector_cosine_ops);
