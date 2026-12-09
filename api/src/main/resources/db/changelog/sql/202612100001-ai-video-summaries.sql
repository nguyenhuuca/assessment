-- AI Video Chat (ADR-0044 amendment 2026-12-10): one AI-written summary of each video's thumbnail, in a side table.
-- The summary is part of the embedded text; thumbnail_ref is the thumbnail_path it was written from, so a new
-- thumbnail makes it stale. video_sources stays unchanged.
CREATE TABLE video_ai_summaries
(
    video_id      BIGINT      PRIMARY KEY REFERENCES video_sources (id) ON DELETE CASCADE,
    summary       TEXT        NOT NULL,
    model         VARCHAR(64) NOT NULL,
    thumbnail_ref TEXT        NOT NULL,
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
