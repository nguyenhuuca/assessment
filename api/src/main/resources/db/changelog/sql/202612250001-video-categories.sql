-- Video categories managed by admins (ADR-0048). One optional category per video; deleting a category
-- leaves its videos uncategorized (ON DELETE SET NULL). The slug never changes after creation.
CREATE TABLE video_categories
(
    id         BIGSERIAL PRIMARY KEY,
    slug       VARCHAR(40) NOT NULL UNIQUE,
    name_vi    VARCHAR(60) NOT NULL,
    name_en    VARCHAR(60) NOT NULL,
    icon       VARCHAR(40) NOT NULL,
    sort_order INT         NOT NULL DEFAULT 0,
    active     BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO video_categories (slug, name_vi, name_en, icon, sort_order)
VALUES ('funny', 'Hài hước', 'Funny', 'sentiment_very_satisfied', 10),
       ('drama', 'Chính kịch', 'Drama', 'movie', 20),
       ('music', 'Âm nhạc', 'Music', 'music_note', 30),
       ('other', 'Khác', 'Other', 'category', 40);

ALTER TABLE video_sources
    ADD COLUMN category_id BIGINT NULL REFERENCES video_categories (id) ON DELETE SET NULL;

CREATE INDEX idx_video_sources_category_id ON video_sources (category_id);
