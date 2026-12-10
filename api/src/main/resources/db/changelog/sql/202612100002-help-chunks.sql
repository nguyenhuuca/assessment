-- AI Help Docs (plan-ai-help-docs D4): chunks of docs/help/*.md with their embeddings, in an own table so video
-- retrieval stays unchanged. audience 'all' = every user, 'admin' = admins only (filtered in SQL by the JWT role).
CREATE TABLE help_chunks
(
    id         BIGSERIAL    PRIMARY KEY,
    source     VARCHAR(255) NOT NULL,
    heading    TEXT         NOT NULL,
    part       INT          NOT NULL,
    audience   VARCHAR(16)  NOT NULL CHECK (audience IN ('all', 'admin')),
    title      TEXT         NOT NULL,
    content    TEXT         NOT NULL,
    text_hash  CHAR(64)     NOT NULL,
    model      VARCHAR(64)  NOT NULL,
    embedding  vector(1536) NOT NULL,
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_help_chunks_key UNIQUE (source, heading, part)
);

CREATE INDEX idx_help_chunks_hnsw ON help_chunks USING hnsw (embedding vector_cosine_ops);
CREATE INDEX idx_help_chunks_audience ON help_chunks (audience);
