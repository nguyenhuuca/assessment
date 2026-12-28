--liquibase formatted sql
--changeset funnyapp:202612280001-job-lock
CREATE TABLE job_lock (
    name          VARCHAR(64)  PRIMARY KEY,      -- = scheduled_job.name / JobRegistry key
    locked_by     VARCHAR(128) NOT NULL,         -- holder id <host>-<hex>
    locked_until  TIMESTAMPTZ  NOT NULL,         -- lease end, DB clock
    last_fire_at  TIMESTAMPTZ,                   -- last cron slot taken; NULL = only manual runs so far
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
--rollback DROP TABLE job_lock;
