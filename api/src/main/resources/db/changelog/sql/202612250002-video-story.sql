-- Creator's story / background of a video, written by admins and read by viewers from the player
-- (plain text, line breaks kept, at most 5000 characters, checked in AdminVideoServiceImpl). NULL = none.
ALTER TABLE video_sources
    ADD COLUMN story TEXT NULL;
