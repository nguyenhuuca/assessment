--liquibase formatted sql
--changeset funnyapp:202701020001-video-view-daily
-- Real views per video and Vietnam calendar day, written with video_sources.view_count by ViewCountWriter.
CREATE TABLE video_view_daily (
    video_id BIGINT NOT NULL REFERENCES video_sources (id) ON DELETE CASCADE,
    day      DATE   NOT NULL,                    -- calendar day in Asia/Ho_Chi_Minh
    views    BIGINT NOT NULL,
    PRIMARY KEY (video_id, day)
);
CREATE INDEX idx_video_view_daily_day ON video_view_daily (day);
--rollback DROP TABLE video_view_daily;
