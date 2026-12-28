--liquibase formatted sql

--changeset funnyapp:00-pre-liquibase-baseline
--comment: Tables that prod created by hand before Liquibase was added (users, share_links). Only an empty database runs this; every existing one already has them and marks it ran.
--preconditions onFail:MARK_RAN
--precondition-sql-check expectedResult:0 SELECT count(*) FROM information_schema.tables WHERE table_schema = current_schema() AND table_name IN ('users', 'share_links')
CREATE TABLE users (
    id         integer GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_name  text,
    password   text,
    created_at timestamp(0) with time zone,
    updated_at timestamp(0) with time zone
);

CREATE TABLE share_links (
    id          integer GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    url_link    text,
    embed_link  text,
    created_at  timestamp(0) with time zone,
    updated_at  timestamp(0) with time zone,
    description text,
    title       text,
    user_id     integer,
    up_count    integer,
    down_count  integer
);
--rollback DROP TABLE share_links; DROP TABLE users;
