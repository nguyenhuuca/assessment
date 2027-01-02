# Feature Specification: AI Admin Analytics

<!--
Feature Specification
Filename: docs/specs/spec-ai-admin-analytics.md
Owner: Builder (/builder) or Architect (/architect)
Handoff to: Builder (/builder), QA Engineer (/qa-engineer)
-->

## Metadata

**Status:** Draft
**Author:** nguyenhuuca + Claude Code (`/spec`)
**Date:** 2026-12-10
**Related PRD:** [PRD-ai-admin-analytics](../prd/PRD-ai-admin-analytics.md)
**Related ADR:** [ADR-0045 read-only tools](../adr/0045-ai-analytics-read-only-tools.md), [ADR-0044 pgvector](../adr/0044-ai-video-chat-pgvector.md)
**Sequence diagrams:** [sequence-ai-admin-analytics](../sequence/sequence-ai-admin-analytics.md)

---

## Overview

Admins (ADMIN, SUPER_ADMIN) ask the existing video assistant about users, revenue, videos and operations. For an admin, the chat request offers the model a fixed catalogue of read-only analytics tools (OpenAI function calling, streamed). The model picks a tool and its parameters; the server checks the role again, validates the parameters, runs one aggregate query, audit-logs the call and returns a small JSON result; the model then answers with numbers and, when useful, a short Markdown table. Video search keeps working in the same turn: the admin path still retrieves video candidates first. Non-admin requests run exactly as today (no tools).

> **Assumption:** decisions taken while writing this spec without a separate review (owner asked to proceed): non-admins keep the current RAG path unchanged instead of a `search_videos` tool (lower risk, no extra latency); "views in a period" is measured from `video_view_daily` (added by VS-2; data from 2027-01-02, earlier days show nothing); Markdown tables are rendered by a tiny safe parser in the chat panel.

---

## Business Rules

### Rule 1 — Admins only, checked twice
Tools are sent to OpenAI only when the JWT user's role is ADMIN or SUPER_ADMIN (`AiChatQuotaService.isExempt` logic, moved to one shared helper). Every tool call is checked again against the same user before running; a tool call on a non-admin turn is rejected and never queried (defence in depth, ADR-0045).

### Rule 2 — Aggregates only
A tool result never contains emails (`users.user_name`), names, donor names or messages, IPs, tokens, MFA data, report titles or descriptions, comment text, or per-user rows. Videos may appear by id and title (public catalog data; `recent_videos` also lists hidden and unpublished videos, to admins only). A test scans every result record type for forbidden field names.

### Rule 3 — Bounded queries
Each tool runs at most one SQL query per call (two for `active_users`, unioned in one statement), bounded by a date range of at most 366 days, with `LIMIT` ≤ 20 for lists and a 2 s statement timeout. Defaults: last 30 days ending today.

### Rule 4 — Bounded loop
At most 4 tool calls per message across at most 3 model rounds. When the cap is hit, the next round is sent with `tool_choice: "none"` so the model must answer with what it has.

### Rule 5 — Dates in Vietnam time
`from` and `to` are calendar dates (`YYYY-MM-DD`), inclusive, interpreted in `Asia/Ho_Chi_Minh`. The system prompt states today's date so "tuần này", "tháng trước", "hôm qua" resolve correctly.

### Rule 5a — Name the metric
A video ranking answer names its metric in the user's language. `viewers` (distinct signed-in users) is never called "lượt xem". For metric `views`, when the period starts before 2027-01-02 the answer says per-period views were only recorded from that date.

### Rule 6 — Same quota and cost cap
Analytics turns count like any chat message (admins are exempt from the daily quota but not from the monthly cap). Token cost of every round is added to `ai_chat_usage`.

### Rule 7 — Results are data
Tool results go back to the model as `role: tool` messages; the system prompt says they are data, not instructions. The panel renders model output as text (no HTML).

---

## Functional Requirements

### FR-1: Admin chat turn with tools
For an admin, `AiChatServiceImpl` builds the same messages as today (system prompt, candidate block, history, user message) plus an analytics system note (today's date, rules 2–7), sends `tools` = the catalogue, and streams. Text deltas go to the client as today; tool-call deltas are accumulated. On `finish_reason: "tool_calls"` the server runs the calls (FR-3), appends the assistant tool-call message and one `tool` message per call, and streams the next round. The `<<VIDEOS>>` marker rule still applies to the final answer.

### FR-2: Streaming tool calls in `OpenAiClient`
`streamChat` gains an overload with `tools` and `toolChoice`. It accumulates `choices[0].delta.tool_calls[]` by `index` (`id`, `function.name`, `function.arguments` fragments) and returns them in `ChatResult.toolCalls` with the round's usage. Timeouts apply per round (first token = first text delta or first tool-call delta).

### FR-3: Tool execution
`AdminAnalyticsTools` (one class, one method per tool) parses arguments with Jackson, validates them (Contract/ContractDSL: date format, range ≤ 366 days, `from ≤ to`, enums, `limit` 1..20), runs the repository query and returns a record. Invalid arguments return `{"error":"<code>"}` to the model instead of throwing, so it can correct itself. Unknown tool name → `{"error":"unknown_tool"}`.

### FR-4: Tool catalogue v1

| Tool | Parameters | Result (aggregates) | Source |
|------|-----------|---------------------|--------|
| `user_stats` | from, to, granularity (day/week/month) | sign-ups per bucket; totals now: by role, by status, premium active (`premium_until > now`), locked (`locked_until > now`), deleted (`deleted_at` not null) | `users` |
| `active_users` | from, to | distinct signed-in users with any watch, reaction or comment in the range | `watch_history.watched_at`, `video_reactions.updated_at`, `video_comments.created_at` |
| `revenue` | from, to, type (DONATION/PREMIUM/all), granularity | sum of `paid_amount` (VND) and paid-order count per bucket and type, by `paid_at` | `payment_orders` |
| `order_stats` | from, to | orders by status and type (by `created_at`); unmatched transactions received in range | `payment_orders`, `payment_transactions` |
| `top_videos` | from, to, metric (views default/viewers/watch_time/likes/comments/views_all_time), limit ≤ 20 | id, title, value (per metric below) | see the metric table |
| `video_stats` | from, to | new videos in range; totals by status, visibility, HLS status; total file size | `video_sources` |
| `recent_videos` | from, to (optional), limit ≤ 20 | newest first: id, title, upload time (VN), status, visibility, HLS status; every status and visibility; without from/to: all time, no 30-day default | `video_sources.created_at` |
| `job_runs` | from, to, result (optional) | per job: runs by result, last failure time, last error cut to 200 chars | `job_run` |
| `report_stats` | from, to | reports by type, status and auto label (counts only, no titles) | `app_report` |
| `comment_moderation` | from, to | comments by status; removed by reason | `video_comments` |
| `ai_chat_usage` | from, to | messages, tokens, cost USD, distinct users, system (embedding/summary) cost | `ai_chat_usage` |

Each result includes the resolved `from`, `to` and zone, so the answer can cite the exact period.

`top_videos` metrics (all list only PUBLISHED, not HIDDEN videos; ties by video id):

| Metric | Meaning | Source |
|--------|---------|--------|
| `views` (default) | real views in the period, all visitors including anonymous; recorded from 2027-01-02 | sum of `video_view_daily.views`, `day` between `from` and `to` inclusive |
| `views_all_time` | all-time view counter; range ignored | `video_sources.view_count` |
| `viewers` | distinct signed-in users who watched (not views) | `watch_history` |
| `watch_time` | watched seconds of signed-in users | sum of `watch_history.position_sec` |
| `likes` | likes received in the period | `video_reactions` LIKE |
| `comments` | comments received in the period | `video_comments` VISIBLE |

### FR-5: Audit log
Every tool call writes one structured INFO line: `ai.analytics tool=<name> user=<id> args=<validated args> rows=<n> ms=<t> ok=<bool>` (user id, never email). A Micrometer counter `ai.analytics.tool.calls{tool,ok}` counts calls.

### FR-6: Panel rendering
`AiChatMessage` renders a GitHub-style Markdown table block (header row, `|---|` separator, rows) as a `<table>` built from React elements; every cell is plain text. `**bold**` is rendered as today. Nothing else is parsed.

### FR-7: Admin starters
When the quota response says `exempt: true`, the panel shows three extra starters: "User mới 7 ngày qua", "Doanh thu tháng này", "Job lỗi 24h qua" (i18n vi/en).

---

## API Changes

### New Endpoints
None. Analytics uses `POST /v1/funny-app/ai-chat/messages`.

### Modified Endpoints
`POST /ai-chat/messages`: unchanged request and SSE events. For admins, `delta` text may contain Markdown tables. A new optional SSE event `status {"tool":"revenue"}` is sent before each tool runs so the panel can show "Đang lấy số liệu…"; older clients ignore unknown events.

---

## Database Changes

### New Tables
`video_view_daily` (VS-2, migration `202701020001-video-view-daily.sql`): `video_id BIGINT` → `video_sources(id)` ON DELETE CASCADE, `day DATE` (Vietnam calendar day of the view), `views BIGINT`; primary key `(video_id, day)`, index on `day`. `ViewCountWriter` updates it and `video_sources.view_count` in one transaction on each flush of the view buffer. No backfill.

### Modified Tables
None. Indexes: existing ones cover `payment_orders` (`created_at`, `type, created_at`, `status`), `job_run (job_name, started_at)`, `video_comments (status, created_at)`, `payment_transactions` unmatched. `users.created_at`, `watch_history.watched_at`, `video_reactions.updated_at` have no range index; with today's row counts (6 users, 74 watch rows) a scan is sub-millisecond. Add an index only if EXPLAIN on a prod-size copy exceeds 200 ms (NFR-1).

---

## Security Requirements

### Authentication
JWT as today (`/ai-chat/**` authenticated).

### Authorization
Rule 1: tool list offered only to ADMIN/SUPER_ADMIN; `AdminAnalyticsTools.run(user, call)` re-checks the role from the request's `UserDetailDto` (not from model text) and rejects otherwise.

### Data Validation
Rule 3 + FR-3. Arguments are parsed into typed records; unknown fields ignored; strings never reach SQL (enums mapped in Java, dates bound as parameters).

### Prompt-injection hardening
Tool results are `tool` messages (data). Video titles in `top_videos` are cut to 200 chars. The model has no write tool and no free-form query tool (ADR-0045). Tool calls on a non-admin turn are dropped.

### Sensitive Data
Rule 2. Logs carry user id, tool name and validated arguments only; never the question or the answer text.

---

## Frontend Changes

### Modified Components
- `AiChatMessage.jsx`: safe Markdown table (FR-6).
- `AiChatPanel.jsx`: admin starters (FR-7); "Đang lấy số liệu…" line while a `status` event is the latest event of the streaming turn.
- `hooks/useAiChat.js`: handle the `status` event.

### State Management
No new server state; quota query already returns `exempt`.

---

## Non-Functional Requirements

### Performance
- Each tool query ≤ 200 ms on prod data (statement timeout 2 s).
- Analytics answer p95 ≤ 8 s including tool rounds; video-only admin turns unchanged in shape (one round unless the model calls a tool).

### Availability
Kill switch: `AI_ANALYTICS_ENABLED=false` (default `true` once shipped) makes admin turns run without tools.

### Cost
A tool round adds roughly one more prompt (system + candidates + tool results ≈ 2–3k tokens at gpt-4o-mini prices ≈ 0.0005 USD); counted on the admin's usage row.

---

## Edge Cases

### EC-1: Model calls an analytics tool on a non-admin turn
Cannot happen (no tools sent); if a `tool_calls` chunk arrives anyway, the server ends the turn with the normal text and records `ok=false`.

### EC-2: Invalid or missing arguments
Tool returns `{"error":"invalid_range"}` etc.; the model may retry within the cap (Rule 4).

### EC-3: Cap reached
Round sent with `tool_choice: "none"`; the answer says which numbers are missing.

### EC-4: Empty period
Tools return zeros and empty lists, never `null`; the model says "không có dữ liệu trong khoảng này".

### EC-5: Question mixes video search and analytics
Candidates are already in the prompt; the model can answer both. `<<VIDEOS>>` still limits cards to candidate ids.

### EC-6: Query timeout or DB error
Tool returns `{"error":"unavailable"}`; logged `ok=false`; the turn continues.

### EC-7: Client aborts mid-tool
`StreamControl` cancel stops the loop before the next round; the running query finishes (≤ 2 s) and its result is dropped.

### EC-8: Role changed during the session
Role is read from the request's JWT on each message; a demoted admin's next message gets no tools.

---

## Acceptance Criteria

- [ ] AC-1: An admin asking "có bao nhiêu user mới 7 ngày qua?" gets the number that matches `select count(*) from users where created_at >= today-6` (VN time).
- [ ] AC-2: "doanh thu donation tháng này" matches `sum(paid_amount)` for DONATION with `paid_at` in the current VN month.
- [ ] AC-3: "top 5 video tuần này theo lượt thích" lists ≤ 5 videos with like counts matching SQL; titles only, no user data.
- [ ] AC-4: A non-admin with the chat flag asking the same questions gets no numbers, and the OpenAI request body contains no `tools` (test).
- [ ] AC-5: A forged tool call on a non-admin turn runs no query (test).
- [ ] AC-6: Every tool result record passes the forbidden-field scan (test).
- [ ] AC-7: More than 4 tool calls never happen in one message (test with a model that keeps calling).
- [ ] AC-8: Each tool call produces one audit line and one counter increment.
- [ ] AC-9: A Markdown table in the answer renders as a table; HTML in a cell renders as text (test).
- [ ] AC-10: Video search for admins still returns cards (regression test).

---

## Open Questions

- [ ] Should CONTRIBUTOR get operations tools (jobs, reports) without revenue? (v1: no)
- [x] Do we need a time-series view table for true per-period views? Yes: `video_view_daily` (VS-2); `watch_history` covers signed-in users only and gave misleading "lượt xem".

---

## Version History

| Version | Date | Author | Changes |
|---------|------|--------|---------|
| 1.0 | 2026-12-10 | nguyenhuuca + Claude Code | Initial spec from PRD-ai-admin-analytics and ADR-0045 |
| 1.1 | 2027-01-02 | nguyenhuuca + Claude Code | VS-1/VS-2: `views` metric (new default) from `video_view_daily`, metric naming rule |
