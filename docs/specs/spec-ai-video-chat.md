# Feature Specification: AI Video Chat

<!--
Feature Specification
Filename: docs/specs/spec-ai-video-chat.md
Owner: Builder (/builder) or Architect (/architect)
Handoff to: Builder (/builder), QA Engineer (/qa-engineer)
-->

## Metadata

**Status:** Draft
**Author:** nguyenhuuca + Claude Code (`/spec`)
**Date:** 2026-12-08
**Related PRD:** [PRD-ai-video-chat](../prd/PRD-ai-video-chat.md)
**Related ADR:** [ADR-0044 pgvector](../adr/0044-ai-video-chat-pgvector.md)
**Sequence diagrams:** [sequence-ai-video-chat](../sequence/sequence-ai-video-chat.md)

---

## Overview

A signed-in user sends a chat message describing what they want to watch. The server embeds the message, retrieves the nearest playable videos from `video_embeddings` (pgvector), asks the OpenAI chat model to answer using only those candidates, and streams the answer over SSE, ending with up to 5 video cards. Video embeddings are kept in sync with `video_sources` after every catalog change, and a daily per-user quota plus a monthly spend cap bound the OpenAI cost.

---

## Business Rules

### Rule 1 — Signed-in users the feature flag targets
Only authenticated users (valid JWT, credentials version current) **for whom the Harness flag `ai_video_chat_enabled` evaluates to true** may chat. The flag is checked per user through `FeatureFlagService.isEnabled(AppConstant.Flags.AI_VIDEO_CHAT, false)` (target identifier = the user's email), default **off**. Access is decided **only by the flag**: the app checks no role for chat access. The Harness target identifier is `auth.getName()`, which is the user's **email** from the JWT (not the numeric user id), so targets on Harness must be emails. Rollout v1: the owner lists the accounts to enable (initially the admin accounts) as targets or a target group on Harness, by email (option A, owner decision 2026-12-09); widening access is a Harness change, no deploy. Guests get 401; signed-in users outside the target get 403 `error.aiChat.notEnabled`. The webapp shows the chat button only when `GET /ai-chat/quota` returns `enabled: true` (guests: hidden).

The flag is evaluated **on the request thread before the SSE stream starts**: the streaming thread has no security context, so `FeatureFlagServiceImpl.currentUserId()` would return `"system"` there. `app.ai-chat.enabled` stays as a server-side kill switch (both must be on).

### Rule 2 — Suggestions come only from retrieved, playable videos
The server retrieves the top **10** candidates (`app.ai-chat.top-k`) by cosine distance among videos with `status = 'PUBLISHED'` and `visibility <> 'HIDDEN'` that have an embedding for the current model. The model may reference only those ids. The server drops every id not in the candidate set, drops duplicates, keeps the model's order, and sends at most **5** cards (`app.ai-chat.max-suggestions`). A video without an embedding is never suggested.

### Rule 3 — Re-check before sending cards
Immediately before the final `videos` event the server reloads the chosen videos and drops any that are no longer `PUBLISHED` or are `HIDDEN` (or deleted). The text already streamed is not changed.

### Rule 4 — Daily quota per user
A user may send **20** successful messages per calendar day (`app.ai-chat.daily-limit`), day boundary 00:00 **Asia/Ho_Chi_Minh**. A message counts when the server has started streaming a model answer (first `delta` sent). Validation errors, quota/limit refusals, `error.aiChat.disabled`, and upstream errors before the first token do not count. A message aborted by the client after the first token counts.

### Rule 5 — Admins are exempt from the daily quota
Users with role `ADMIN` or `SUPER_ADMIN` skip Rule 4. Their usage is still recorded and still counts toward Rule 6.

### Rule 6 — Monthly spend cap
The server estimates the cost of every OpenAI call (chat + embeddings) from the token usage the API returns and the configured prices, and sums it per calendar month (Asia/Ho_Chi_Minh). When the month's total reaches `app.ai-chat.monthly-budget-usd` (**10 USD** assumed), new chat messages return `503 error.aiChat.disabled` until the next month or until the cap is raised. Embedding sync for catalog changes keeps running (it is tiny) but is included in the total. The feature can also be turned off with `app.ai-chat.enabled=false`.

### Rule 7 — One running chat per user
A user may have at most one chat stream in progress. A second message while one is streaming returns `409 error.aiChat.busy`.

### Rule 8 — Session context is client-held and capped
The request carries up to **6** previous turns (`history`) plus the new `message`. Each text ≤ **2,000** characters. The server stores no chat text (logs keep ids, lengths, token counts, timings only).

### Rule 9 — Language
The assistant answers in the language of the user's latest message (Vietnamese or English expected; others allowed).

> **Assumption:** quota 20/day and cap 10 USD/month are starting values; both are config properties.

---

## Functional Requirements

### FR-1: Send a chat message (streamed)
`POST /v1/funny-app/ai-chat/messages` validates input (Rule 8), checks the feature switch and monthly cap (Rule 6), the per-user lock (Rule 7) and the quota (Rules 4–5), then streams the answer as SSE events (`delta`*, `videos`, `done`) or `error`.

### FR-2: Retrieval
Embedding input = the last 2 user messages joined by `\n` (new message last), trimmed to 2,000 chars. One OpenAI embeddings call (`text-embedding-3-small`, 1,536 dims). Nearest-neighbour query (Rule 2) on `video_embeddings` joined with `video_sources`.

### FR-3: Prompting and answer format
System prompt (frozen): role, rules (only suggest from the candidate list, say plainly when nothing fits, answer briefly, same language as the user), candidates as a delimited data block (`id`, title, description ≤ 300 chars), history and message as user/assistant turns. The model writes its reply text, then on the last line a marker followed by a JSON array of ids: `<<VIDEOS>>[12,48,7]`. The server streams text up to the marker as `delta` events and parses the ids after it.

### FR-4: Quota status
`GET /v1/funny-app/ai-chat/quota` returns limit, used today, remaining, reset time, whether the user is exempt, and whether the feature is enabled.

### FR-5: Embedding sync
`FeedCache.invalidate()` already runs after commit on every catalog write path (AdminVideoServiceImpl status/priority/details/visibility/delete/HLS, VideoStorageServiceImpl Drive save/upsert, DriveVideoDownloaderImpl, HlsTranscodeWorker, StreamVideoServiceImpl.updateDesc). Its `onInvalidate(Runnable)` listeners receive **no video ids**, so the sync is a debounced sweep: a new listener schedules `VideoEmbeddingService.syncStale()` 5 s after the last invalidation (bursts coalesced). The sweep selects videos with no embedding row, or whose sha256 of `title + newline + desc` differs from `video_embeddings.text_hash`, or whose model differs (≤ 50 per sweep), re-embeds and upserts them. Hard deletes are covered by the FK cascade.

### FR-6: Backfill and re-index
Scheduled job `ai-chat-embedding-sync` (registered in the job registry, cron default every 30 min) embeds rows that are missing, stale (hash/model differ) — batched (≤ 50 per run, ≤ 2 embedding calls/second). Admin endpoint triggers it for all videos or one video.

### FR-7: Webapp chat panel
Entry point in the top bar (desktop) and the header (mobile), rendered only when the quota endpoint says `enabled: true` for the current user (Rule 1). Panel with message list, input (Enter to send, Shift+Enter newline), "New chat", starter prompts, streamed text, video cards (existing card component, watched badge), quota line ("Còn 17 lượt hôm nay"), error states per error code. Guests and users outside the flag target do not see the button.

### FR-8: Measurement
Structured INFO log lines (contract for Grafana Loki, do not change without updating the board): `AI_CHAT message user=… candidates=… suggested=… inTok=… outTok=… firstTokenMs=… totalMs=…`, `AI_CHAT limit user=… code=…`, `AI_CHAT open video=… user=…` (from FR-9). Micrometer: `ai.chat.first_token` and `ai.chat.total` timers, `ai.chat.requests{outcome}` counter, `ai.chat.cost.usd` gauge (month to date).

### FR-9: Suggestion opened
`POST /v1/funny-app/ai-chat/opened` `{ "videoId": 48 }` records that a suggested card was opened (log line + counter). Fire-and-forget from the webapp when a chat card is clicked.

---

## API Changes

### New Endpoints

#### POST /v1/funny-app/ai-chat/messages

**Description:** Send a message and receive the answer as a Server-Sent Events stream.

**Auth:** Required (JWT Bearer)
**Rate limit:** `@RateLimited(permit = 10)` per user per minute, plus Rules 4–7

**Request**

```json
{
  "message": "video hài ngắn về mèo",
  "history": [
    { "role": "user", "content": "có video nào vui không" },
    { "role": "assistant", "content": "Bạn thích chủ đề gì?" }
  ]
}
```

**Response — Success:** `200`, `Content-Type: text/event-stream`, `Cache-Control: no-cache`, `X-Accel-Buffering: no`.

```text
event: delta
data: {"text":"Đây là vài video "}

event: delta
data: {"text":"hài về mèo bạn có thể thích:"}

event: videos
data: {"items":[{"id":48,"title":"…","thumbnailPath":"…","durationSec":29,"viewCount":102}]}

event: done
data: {"remaining":17,"resetsAt":"2026-12-09T00:00:00+07:00"}
```

`videos.items` uses the existing `VideoDto` shape (same as the feed). `items` may be empty.

**Response — Error** (before the stream starts: normal JSON `ResultErrorInfo` envelope with the HTTP status; after it started: one `event: error` with `{"code","message"}` and the stream closes)

| HTTP Status | Code | Message | Condition |
|-------------|------|---------|-----------|
| 400 | `error.aiChat.messageInvalid` | Message is empty or too long | `message` blank, any text > 2,000 chars, `history` > 6 items, role not `user`/`assistant` |
| 401 | `error.auth.required` | Sign in to chat | Missing/invalid/revoked JWT |
| 403 | `error.aiChat.notEnabled` | Chat is not available for your account | Flag `ai_video_chat_enabled` is false for this user (Rule 1) |
| 409 | `error.aiChat.busy` | A reply is still in progress | Rule 7 |
| 429 | `error.aiChat.dailyLimit` | Daily chat limit reached | Rule 4 (body includes `resetsAt`) |
| 429 | rate-limit key (existing) | Too many requests | `@RateLimited` |
| 503 | `error.aiChat.disabled` | Chat is temporarily unavailable | Rule 6, `enabled=false`, or 8 streams running |
| 502 | `error.aiChat.upstream` | The assistant is unavailable, try again | OpenAI 5xx/429/network error |
| 504 | `error.aiChat.timeout` | The assistant took too long | No first token within 20 s, or whole answer > 60 s |

> Codes follow the repo convention: `CustomException.of(status, subCode, messageKey)`; `RestExceptionHandler` puts the i18n key in `error.code`, and the webapp reads `code`. The SSE `error` event carries the same key as `code`. The webapp's generic 503 → `SERVER_BUSY` mapping (load shedding) must not hide `error.aiChat.disabled`: the chat stream client reads the JSON body itself.

#### GET /v1/funny-app/ai-chat/quota

**Auth:** Required · **Rate limit:** `@RateLimited(permit = 30)`

```json
{ "status": "SUCCESS", "data": { "enabled": true, "exempt": false, "limit": 20, "used": 3, "remaining": 17, "resetsAt": "2026-12-09T00:00:00+07:00" } }
```

`enabled` = kill switch on AND month cost below the cap AND the flag `ai_video_chat_enabled` is true for this user (Rule 1); the webapp shows the chat button only when it is true. The flag decides `enabled`, nothing else is returned to users outside the target.

#### POST /v1/funny-app/ai-chat/opened

**Auth:** Required · **Rate limit:** `@RateLimited(permit = 60)` · Request `{ "videoId": 48 }` · Response `204`. `400` when `videoId` missing.

#### POST /v1/funny-app/admin/ai-chat/reindex

**Auth:** `ADMIN`/`SUPER_ADMIN` (admin path matcher) · **Rate limit:** `@RateLimited(permit = 5)` · `@AuditLog("AI chat reindex")`
Request `{ "videoId": 48 }` or `{}` (all). Response `202` `{ "status": "SUCCESS", "data": { "queued": 70 } }`.

### Modified Endpoints

None. (`AdminVideoServiceImpl` / Drive / import write paths gain an after-commit enqueue call; their HTTP contracts do not change.)

---

## Database Changes

### New Tables

```sql
-- api/src/main/resources/db/changelog/sql/202612080001-ai-chat-embeddings.sql
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE video_embeddings (
    video_id    BIGINT       PRIMARY KEY REFERENCES video_sources (id) ON DELETE CASCADE,
    model       VARCHAR(64)  NOT NULL,
    dimensions  INT          NOT NULL,
    text_hash   CHAR(64)     NOT NULL,          -- sha256 of the embedded text
    embedding   vector(1536) NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_video_embeddings_hnsw ON video_embeddings USING hnsw (embedding vector_cosine_ops);

-- api/src/main/resources/db/changelog/sql/202612080002-ai-chat-usage.sql
CREATE TABLE ai_chat_usage (
    user_id        BIGINT      NOT NULL,        -- users.id; 0 = system (embedding sync)
    usage_date     DATE        NOT NULL,        -- Asia/Ho_Chi_Minh calendar day
    messages       INT         NOT NULL DEFAULT 0,
    input_tokens   BIGINT      NOT NULL DEFAULT 0,
    output_tokens  BIGINT      NOT NULL DEFAULT 0,
    cost_micro_usd BIGINT      NOT NULL DEFAULT 0,
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, usage_date)
);
CREATE INDEX idx_ai_chat_usage_date ON ai_chat_usage (usage_date);
```

- Quota increment is an atomic upsert (`INSERT … ON CONFLICT (user_id, usage_date) DO UPDATE SET messages = messages + 1 …`).
- Month-to-date cost = `SUM(cost_micro_usd) WHERE usage_date >= first day of month`, cached in memory for 60 s.

### Modified Tables

| Table | Change | Column | Type | Notes |
|-------|--------|--------|------|-------|
| — | — | — | — | `video_sources` unchanged (ADR-0044: side table) |

### Infrastructure

The PostgreSQL container image changes from `postgres:17` to a pgvector-enabled image of the same major version (`pgvector/pgvector:pg17-bookworm`) before the migration runs (backup + test restore first; ADR-0044 Validation).

---

## Security Requirements

### Authentication
JWT Bearer via `JWTAuthenticationFilter` (the `/ai-chat/**` paths are not whitelisted). Credentials-version revocation applies.

### Authorization
Chat endpoints: any authenticated user. Re-index: `ADMIN`/`SUPER_ADMIN` through the existing `/v1/funny-app/admin/**` matcher.

### Data Validation

| Field | Rule | Error |
|-------|------|-------|
| `message` | not blank after trim, ≤ 2,000 chars | `error.aiChat.messageInvalid` |
| `history` | ≤ 6 items; each `role` ∈ {`user`,`assistant`}, `content` ≤ 2,000 chars | `error.aiChat.messageInvalid` |
| `videoId` (opened, reindex) | positive long | `400` |

### Prompt-injection hardening
- Candidates, history and message are passed as data (delimited block / separate turns), never concatenated into the system prompt.
- The model has no tools and cannot trigger actions; the only machine-read output is the id list, which is whitelisted against the candidates (Rule 2).
- Output text is rendered as plain text in the webapp (no HTML/markdown links), so injected links or scripts cannot run.

### Sensitive Data
- No chat text in DB or logs; log message length and token counts only.
- Sent to OpenAI: user message + history + public video metadata. No email, user id, or JWT.
- `GPT_KEY` only from the environment; never logged.

---

## Caching Impact

| Cache | Impact | Action |
|-------|--------|--------|
| `FeedCache` and its `onInvalidate` listeners | Writes (catalog changes) | Add a listener that enqueues the changed video ids for embedding sync (FR-5) |
| Month-to-date cost | New in-memory value | 60 s TTL; refreshed after every usage upsert |
| Quota status | Not cached | One indexed PK read per request |

---

## Frontend Changes

### New Routes

| Path | Component | Auth Required |
|------|-----------|---------------|
| — | `AiChatPanel.jsx` opens as an overlay/sheet from any route | Yes (guests see sign-in prompt) |

### Modified Components

| Component | File | Change |
|-----------|------|--------|
| AppShell | `webapp/src/components/layout/AppShell.jsx` | Chat button in the top bar (desktop) and mobile header |
| Video card | existing feed/explore card | Reused inside the chat; click logs FR-9 then navigates to `/v/{id}` |
| API client | `webapp/src/api/aiChat.js` (new) | `send` via `sseStream.js` (POST + Authorization, abort on close), `quota`, `opened` |

### State Management
- Chat turns: local component state (not persisted; "New chat" clears).
- Quota: React Query `['aiChat', 'quota']`, refetched after each `done`/`error`.
- Abort: closing the panel or "New chat" aborts the in-flight stream (AbortController).
- i18n keys in `common`/new `aiChat` namespace (vi, en).

---

## Event / Job Changes

### Domain Events

| Event | Change | Schema |
|-------|--------|--------|
| `FeedCache.onInvalidate` | New listener | Enqueue affected video ids (or "all") for FR-5 |

### Scheduled Jobs

| Job | Schedule | Purpose |
|-----|----------|---------|
| `ai-chat-embedding-sync` | `0 */30 * * * *` (DB-configurable like other jobs) | Backfill missing/stale embeddings, ≤ 50 per run |

---

## Non-Functional Requirements

### Performance

| Operation | Target | Notes |
|-----------|--------|-------|
| First `delta` after request | p95 ≤ 2 s | Embedding (~150 ms) + retrieval (< 50 ms) + model first token |
| Complete answer incl. `videos` | p95 ≤ 5 s | |
| Retrieval query | ≤ 50 ms at 10,000 videos | HNSW, cosine |
| Quota check + upsert | ≤ 5 ms | PK access |

### Availability
Chat failures never affect other endpoints. No DB connection is held while waiting on OpenAI (quota check and upsert are short transactions before/after). Global cap of **8** concurrent chat streams (`app.ai-chat.max-streams`); beyond it `503 error.aiChat.disabled` with `Retry-After: 5`.

### Scalability
Single JVM: per-user lock and month-to-date cost are in memory; quota and usage are in the DB, so restarts keep counts. nginx: add `/api/v1/funny-app/ai-chat/messages` to the `limit_conn` exclusion map (streams), `proxy_read_timeout` ≥ 75 s (server-only config).

---

## Edge Cases

### EC-1: Video hidden or deleted between retrieval and cards
Rule 3 re-check drops it from `videos`; text may still mention it by name (accepted). Videos without an embedding are never candidates.

### EC-2: Client closes the panel / tab mid-answer
The `SseEmitter` completion/timeout callback cancels the OpenAI request (stream closed) within 1 s; usage already reported is recorded; the message counts toward the quota if a `delta` was sent (Rule 4).

### EC-3: Concurrent requests
Two messages from the same user at once: the second gets `409 error.aiChat.busy` (in-memory per-user lock, released in `finally` and on emitter completion/timeout/error). Quota upsert is atomic, so two tabs near the limit cannot both exceed it by more than the in-flight message.

### EC-4: Model returns unknown ids or a broken marker
Ids not in the candidate set are dropped; a missing/unparseable `<<VIDEOS>>` line → `videos.items = []`, WARN log `AI_CHAT bad-ids`. Any text after the marker is never streamed.

### EC-5: Exactly at the quota
20th message of the day → allowed (`remaining: 0` in `done`); 21st → `429 error.aiChat.dailyLimit`. Exempt roles never get it.

### EC-6: Monthly cap reached mid-answer
The running answer completes; the next message gets `503 error.aiChat.disabled`.

### EC-7: Empty catalog or no embeddings yet
Retrieval returns 0 candidates → the model is told nothing is available and replies so; `videos.items = []`.

### EC-8: OpenAI rate limit / outage
Before the first token → `502 error.aiChat.upstream` (not counted). After → `event: error` and close (counted).

---

## Acceptance Criteria

- [ ] Guest `POST /ai-chat/messages` → 401; signed-in user gets an SSE stream with `delta`…, `videos`, `done`.
- [ ] Every card in `videos` is a PUBLISHED, non-HIDDEN video from the 10 retrieved candidates; at most 5; unknown ids from the model are dropped (unit test with a fake model).
- [ ] Hiding a video makes it disappear from suggestions without a manual re-index (integration of FR-5 + Rule 3).
- [ ] 21st message of a day → 429 `error.aiChat.dailyLimit` with `resetsAt` at 00:00 Asia/Ho_Chi_Minh; admins never get it.
- [ ] Month-to-date cost ≥ cap → 503 `error.aiChat.disabled`; not counted toward the quota.
- [ ] Second concurrent message → 409 `error.aiChat.busy`.
- [ ] Closing the panel cancels the OpenAI call (verified with a fake upstream that records cancellation).
- [ ] No chat text in DB tables or log lines (test on the log appender).
- [ ] Retrieval query uses the HNSW index (EXPLAIN in an integration check) and returns ≤ 50 ms at 10,000 rows.
- [ ] Webapp: streamed text, cards open `/v/{id}`, quota line updates, each error code has its message (vi/en), guest sees sign-in prompt.
- [ ] `mvn verify` ≥ 90 % coverage; vitest + lint + build pass; `BeanConstructorTest` green.

---

## Open Questions

- [ ] Final chat model id and prices (input/output per 1M tokens) for the cost estimate — config `app.ai-chat.price.*`.
- [ ] Exact daily quota and monthly cap after the first month of data.
- [ ] Desktop panel layout (side panel vs centred dialog) — design spec.

---

## Version History

| Version | Date | Author | Change |
|---------|------|--------|--------|
| 1.0 | 2026-12-08 | nguyenhuuca + Claude Code | Initial draft from PRD-ai-video-chat and ADR-0044; owner answers: max 5 suggestions, playable only, quota per successful message (VN day), admins exempt, error codes 400/401/409/429/502/503/504, edge cases EC-1…EC-8 |
