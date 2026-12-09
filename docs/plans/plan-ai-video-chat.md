# Plan: AI Video Chat

| Field | Value |
|-------|-------|
| Status | ✅ Done (2026-12-09): deployed admin-only behind Harness flag `ai_video_chat_enabled` (target group `TestChatAIUsers`); follow-ups in TASKS.md |
| Date | 2026-12-08 |
| Size | Medium feature (≈ 1–2 weeks): PRD + ADR + spec + sequence diagrams |
| Related | [PRD](../prd/PRD-ai-video-chat.md) · [ADR-0044 pgvector](../adr/0044-ai-video-chat-pgvector.md) · [Spec](../specs/spec-ai-video-chat.md) · [Sequence diagrams](../sequence/sequence-ai-video-chat.md) |

## Goal

Signed-in users describe what they want to watch and get a streamed answer with up to 5 playable videos from the catalog (spec Rules 1–9). Retrieval uses OpenAI embeddings in a pgvector side table; cost is bounded by a daily per-user quota and a monthly cap.

## Current state (explored 2026-12-08, four explorers)

| Area | Today | Consequence for the plan |
|------|-------|--------------------------|
| OpenAI | `ChatGptServiceImpl` uses the shared `RestTemplate` (connect 5 s, read 45 s), blocking, models hard-coded (`gpt-4.1`, `gpt-4o`); key `app.gpt-key` (`GPT_KEY`), URL `app.chatgpt-url` | New streaming client on the JDK `HttpClient` (pattern: `JdkGitHubIssueClient`, `SepayTransferFeed`: `@Autowired` public ctor + package-private ctor for tests); per-request `.timeout()` and a first-token watchdog |
| SSE server | `InMemorySsePublisher` (30 min emitters, heartbeat, cleanup on completion/error/timeout); controller sets `no-cache` + `X-Accel-Buffering: no` | Chat stream copies the header and callback pattern; one short-lived emitter per message |
| Async | `@Async` runs on Spring's `applicationTaskExecutor` (virtual threads, asserted by `AsyncExecutorVirtualThreadTest`); workers also use `newVirtualThreadPerTaskExecutor()` | Chat streaming loop and embedding sweep run on virtual threads |
| Catalog hooks | `FeedCache.invalidate()` runs after commit on every catalog write path; `onInvalidate(Runnable)` listeners get **no ids** (only `CollectionCache` listens) | Embedding sync = debounced sweep comparing `text_hash` (spec FR-5) |
| Jobs | `JobRegistry` constant + `Map.entry` → `AppScheduler` method; row seeded in `scheduled_job` by Liquibase; runs recorded by `JobRunService` | New job `ai-chat-embedding-sync` follows the same three steps |
| Config | `AppProperties` nested static classes (e.g. `Backup`, `Hls`) mapped from `application.yaml` with env defaults | New `AppProperties.AiChat` (`app.ai-chat.*`) |
| Errors | `CustomException.of(status, subCode, messageKey)`; `RestExceptionHandler` sets `error.code = messageKey` (dotted i18n keys) | Codes `error.aiChat.*` (spec updated) |
| Rate limit | `@RateLimited` keys by `USER:<email>` when signed in, per handler method | Applied on all chat endpoints |
| DB | Liquibase `includeAll` on `sql/` (filename order `YYYYMMDDNNNN-topic.sql`); no `CREATE EXTENSION` yet; native interface projections (`WatchHistoryRepository.findSummary`); no pgvector/hibernate-vector dependency; **no DB test harness** (migration tests check SQL text) | Native queries with `CAST(:vec AS vector)`; text-check migration test |
| Postgres image | `postgres:17` in `scripts/migration/01-prepare-host.sh`, `docs/guides/runbook-db-restore.md` (incl. restore drill); container `my-postgres` | Image must change **before** the migration ships (AC-0), and restore targets must use the pgvector image |
| Backup | `PgDumpRunner` runs host `pg_dump` against the container | Dump works with the extension; restore needs pgvector on the target |
| Webapp SSE | `api/sseStream.js` `openStream({url, headers, signal, onEvent})`: **GET only**, non-2xx throws `HTTP <status>` without reading the body | Extend for POST + JSON body + error-body parsing |
| Webapp shell | `AppShell.jsx`: desktop top bar right cluster (bell, premium, profile…), mobile overlay controls and bottom nav; modals as local state at the bottom; `ModalHeader`, `app-modal` pattern | Chat button in both, panel rendered like other modals |
| Cards | Explore `ReelTile` (props `video`, `onClick`) with `WatchedBadge`; player route via `pathFor('home', {videoId})` → `/v/<id>` | Reuse `ReelTile` in the chat |
| Guest gating | No shared prompt; components check `isLoggedIn` (e.g. `VoteButtons` hint) | Panel shows a sign-in hint for guests |
| i18n | 14 namespaces, parity test requires vi/en key parity | New `aiChat` namespace in both |
| Client errors | `client.js` maps any 503 to `SERVER_BUSY` | Chat errors are read from the stream body, not `client.js` |

## Decisions

- **D1 — pgvector side table** `video_embeddings` (ADR-0044), HNSW cosine, model + dims + `text_hash` per row.
- **D2 — OpenAI via JDK `HttpClient`** for embeddings and streamed chat completions (SSE lines parsed by hand, Jackson 3 `JsonMapper`); no OpenAI SDK dependency. Model ids and prices in config (`app.ai-chat.chat-model`, `embedding-model`, `price.*`).
- **D3 — Answer format**: reply text then a last line `<<VIDEOS>>[ids]`; the server streams text up to the marker and whitelists ids against the candidates (spec FR-3, Rule 2).
- **D4 — Debounced sweep** for embedding sync (FeedCache gives no ids), plus the scheduled job as a safety net and backfill.
- **D5 — Quota and cost in `ai_chat_usage`** (atomic upsert per user and VN day); month-to-date cost cached 60 s; per-user lock and stream count in memory (single JVM).
- **D6 — Order of rollout**: the Postgres image change (AC-0) is done and verified **before** any commit containing `CREATE EXTENSION vector` is pushed — otherwise Liquibase fails at startup and the app does not boot. Kill switch `app.ai-chat.enabled` defaults to `false`; it is switched on only after the backfill (AC-8).
- **D7 — Admin-only rollout via Harness FF** (owner decision 2026-12-09, option A): flag `ai_video_chat_enabled` (`AppConstant.Flags.AI_VIDEO_CHAT`), default off, evaluated per user with the existing `FeatureFlagService` (target identifier = email). Access is decided only by the flag (no role check in the app). Target identifier = `auth.getName()` = the JWT email, so Harness targets must be **emails, not numeric user ids**; v1 lists the admin accounts. No code change to `FeatureFlagServiceImpl`. Checked on the request thread before streaming; users outside the target get 403 and no chat button.

## Architecture

Flows as in the [sequence diagrams](../sequence/sequence-ai-video-chat.md): (1) streamed chat, (2) refusals before streaming, (3) upstream failure and client abort, (4) debounced embedding sync, (5) backfill job and admin re-index.

New backend units (package `com.canhlabs.funnyapp`): `client/OpenAiClient` (+ `OpenAiStream` line parser), `service/aichat/VideoEmbeddingService`, `service/aichat/AiChatQuotaService`, `service/aichat/AiChatServiceImpl` (+ `AiChatPrompt`, `VideoMarkerParser`), `web/AiChatController`, `web/AdminAiChatController`, `repo/VideoEmbeddingRepository`, `repo/AiChatUsageRepository`, `config/AppProperties.AiChat`.
New webapp units: `api/aiChat.js`, `hooks/useAiChat.js`, `components/aichat/AiChatPanel.jsx` (+ `AiChatMessage.jsx`), `i18n/locales/{vi,en}/aiChat.json`.

## Tasks

Each task merges to `main` on its own (trunk-based); "Blocked by" is merge order. Sizes are changed lines excluding tests.

| ID | Task | Acceptance criteria | Size | Blocked by |
|----|------|--------------------|------|-----------|
| AC-0 | **Postgres → pgvector image (ops, owner go-ahead)**: fresh backup; restore it into a scratch `pgvector/pgvector:pg17-bookworm` container and check row counts + `CREATE EXTENSION vector`; recreate `my-postgres` on the same data volume with the pgvector image (same major 17) in a quiet window; update `scripts/migration/01-prepare-host.sh` and `docs/guides/runbook-db-restore.md` (incl. the drill) to the new image | `SELECT extversion FROM pg_available_extensions WHERE name='vector'` returns a version on prod; app healthy after the DB restart; backup job succeeds once on the new image; old image tag noted for rollback; memory note updated | ~30 (scripts/docs) | — |
| AC-1 | **Schema + config**: Liquibase `202612080001-ai-chat-embeddings.sql` (extension, `video_embeddings`, HNSW) and `202612080002-ai-chat-usage.sql`; job seed `202612080003-ai-chat-embedding-job.sql` (disabled); `AppConstant.Flags.AI_VIDEO_CHAT = "ai_video_chat_enabled"`; `AppProperties.AiChat` + `application.yaml` (`enabled: ${AI_CHAT_ENABLED:false}` kill switch, models, top-k 10, max-suggestions 5, daily-limit 20, monthly-budget-usd 10, max-streams 8, timeouts, prices); repositories with native queries (nearest neighbours joined with `video_sources` filtered PUBLISHED/not HIDDEN, upsert embedding, stale sweep select, usage upsert, month cost sum) | Text-check migration test (like `VideoVisibilityMigrationTest`) for extension, FK cascade, HNSW, usage PK; repository query strings checked (filters present, `CAST(:vec AS vector)`); `BeanConstructorTest`/`PackageCycleTest` green; `mvn verify` ≥ 90 % | ~250 | AC-0 merged-and-deployed **before push** (D6) |
| AC-2 | **OpenAI client**: `OpenAiClient` on JDK `HttpClient` — `embed(text)` and `streamChat(messages, onDelta)` with SSE line parsing, usage capture (`stream_options.include_usage`), per-request timeout, first-token watchdog (20 s), total cap (60 s), cancellation; errors mapped to upstream/timeout exceptions; `GPT_KEY` never logged | Tests against `com.sun.net.httpserver.HttpServer` (pattern `HttpRedirectProbeTest`): embedding parse, streamed deltas in order, usage read, 5xx/429 → upstream, slow first token → timeout, cancel closes the connection; no key in log output | ~300 | — |
| AC-3 | **Embedding sync**: `VideoEmbeddingService.syncStale(limit)` (sha256 of title + newline + desc, model check, embed, upsert, cost into `ai_chat_usage` user 0); `FeedCache.onInvalidate` listener with 5 s debounce on a virtual thread; job `ai-chat-embedding-sync` (`JobRegistry` + `AppScheduler`); `POST /admin/ai-chat/reindex` (ADMIN, `@RateLimited(5)`, `@AuditLog`) | Unit tests: only stale/missing rows re-embedded; burst of invalidations → one sweep; embed failure leaves row stale for next run; reindex queues all/one and returns 202; job registered (registry test) | ~280 | AC-1, AC-2 |
| AC-4 | **Quota and cost**: `AiChatQuotaService` (VN calendar day, exempt ADMIN/SUPER_ADMIN, atomic increment, month-to-date cost cache 60 s, cap check, per-user lock, global stream counter); `GET /ai-chat/quota` (`enabled` includes the per-user flag); `POST /ai-chat/opened` (log line + counter) | Tests: flag false → `enabled: false`; 20th allowed, 21st refused with `resetsAt` 00:00+07:00; admin never refused; cap reached → disabled; lock released on every exit path; opened logs the contract line; controller tests for 401/200/204/400 | ~220 | AC-1 |
| AC-5 | **Chat endpoint**: `POST /ai-chat/messages` → `SseEmitter`; validation (Rule 8), checks in order on the request thread (flag → 403 `error.aiChat.notEnabled`; kill switch/cap/streams → busy → quota), retrieval (embed last 2 user messages, nearest 10), prompt (`AiChatPrompt`: frozen system text, candidates as data block, history turns), stream deltas until the marker, `VideoMarkerParser` (whitelist, dedupe, ≤ 5), re-check status/visibility, `videos` + `done` events, usage record (counts after first delta), abort/timeout/error callbacks cancel the upstream, metrics + `AI_CHAT` log lines, no chat text logged | Tests with a fake `OpenAiClient`: happy path event order; unknown ids dropped; hidden video dropped at re-check; broken marker → 0 cards + WARN; pre-stream refusals return JSON errors with the spec codes and do not count; error after first delta → `error` event and counts; client abort cancels upstream and releases the lock; log appender shows no message text | ~380 | AC-2, AC-3, AC-4 |
| AC-6 | **Webapp foundation**: `sseStream.js` gains `method`, `body`, and reads a JSON error body (`code`, `message`, `resetsAt`) on non-2xx (GET behaviour unchanged for notifications); `api/aiChat.js` (`send`, `quota`, `opened`); `hooks/useAiChat.js` (turn state, streaming, abort, quota query `['aiChat','quota']`); `aiChat` i18n namespace (vi/en) with every error code | Vitest: POST body + headers sent; error body parsed to `{code}`; notifications stream tests unchanged; hook accumulates deltas, attaches cards on `videos`, refetches quota on `done`/`error`, aborts on reset; i18n parity test green | ~250 | — (API contract from the spec; can merge before AC-5) |
| AC-7 | **Chat panel**: `AiChatPanel` (desktop dialog / mobile full-screen sheet via `app-modal` + `ModalHeader`), entry buttons in the `AppShell` top bar and mobile overlay controls, message list, input (Enter / Shift+Enter), starter prompts, "New chat", streamed text as plain text, `ReelTile` cards (click → `opened` then `/v/<id>`), quota line, per-code error messages, button rendered only when `quota.enabled` (guests and non-targeted users: no button) | Vitest + Testing Library: no button for guests or `enabled: false`; send → streamed text then cards; card click logs and navigates; each error code shows its message; closing aborts; lint + build pass; checked in the browser (desktop + mobile, light/dark) | ~350 | AC-6 (design spec optional: `/ui-ux-designer` → `docs/specs/design-spec-ai-video-chat.md`) |
| AC-8 | **Rollout + verify (ops)**: nginx `map` excludes `/api/v1/funny-app/ai-chat/messages` from `limit_conn` (server-only); push AC-1…AC-7 (owner approval per push); run `ai-chat-embedding-sync` once and confirm every playable video has an embedding; set `AI_CHAT_ENABLED=true` and the budget in `.env`; on Harness create flag `ai_video_chat_enabled` (off) and serve true only to the chosen targets (identifier = account email; v1: the admin accounts); owner smoke test in the browser; Grafana: AI chat row (requests by outcome, first-token p95, month cost, suggestion open rate from Loki lines); docs: `tech-strategy.md` (Data → pgvector, ADR-0044), ADR-0044 → Accepted, tracking, memory (server-only nginx change) | Embeddings count = playable videos; first token p95 ≤ 2 s on 20 owner test messages (server metrics); no `limit_conn` 503 on the chat path; dashboard panels show data; docs updated in the same commits | ~60 (+ server config) | AC-5, AC-7 |

### Dependency graph

```
AC-0 (ops, before any push of AC-1)
AC-1 ──┬──> AC-3 ──┐
AC-2 ──┘           ├──> AC-5 ──┐
AC-1 ─────> AC-4 ──┘           ├──> AC-8
AC-6 ──────────────> AC-7 ─────┘
```

Parallel waves: **Wave 1** AC-1, AC-2, AC-6 (AC-1 pushed only after AC-0); **Wave 2** AC-3, AC-4, AC-7; **Wave 3** AC-5; **Wave 4** AC-8.

## Risks

| Risk | Mitigation |
|------|------------|
| Pushing AC-1 before the image change takes prod down (Liquibase `CREATE EXTENSION` fails) | D6; AC-1 commit message and TASKS line say "push only after AC-0"; flag stays off until AC-8 |
| No DB test harness: SQL with `vector` is never executed in CI | Text-check tests + run the migrations and the retrieval query once on a scratch pgvector container in AC-0/AC-1 (manual, documented in the PR body) |
| OpenAI streaming format or usage fields differ from assumptions | AC-2 tests built from a recorded real response (no key in the fixture); Context7 check of the chat completions streaming docs before coding |
| Single vCPU contention | Global stream cap (8), per-user lock, no DB connection held while streaming |
| Cost overrun | Flag off by default, daily quota, monthly cap, Grafana month-cost panel with 80 % alert |

## Out of scope

Chat history storage, personalisation from watch history, video content understanding, voice, Premium tiers (PRD Out of Scope).
