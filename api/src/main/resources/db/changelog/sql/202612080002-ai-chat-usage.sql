-- AI Video Chat usage per user and day (Asia/Ho_Chi_Minh calendar day); user_id 0 = system (embedding sync).
CREATE TABLE ai_chat_usage
(
    user_id        BIGINT      NOT NULL,
    usage_date     DATE        NOT NULL,
    messages       INT         NOT NULL DEFAULT 0,
    input_tokens   BIGINT      NOT NULL DEFAULT 0,
    output_tokens  BIGINT      NOT NULL DEFAULT 0,
    cost_micro_usd BIGINT      NOT NULL DEFAULT 0,
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, usage_date)
);

CREATE INDEX idx_ai_chat_usage_date ON ai_chat_usage (usage_date);
