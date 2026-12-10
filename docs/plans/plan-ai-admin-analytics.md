# Plan: AI Admin Analytics

<!--
Implementation plan
Filename: docs/plans/plan-ai-admin-analytics.md
Inputs: PRD-ai-admin-analytics, ADR-0045, spec-ai-admin-analytics, sequence-ai-admin-analytics
-->

**Status:** Done (2026-12-10) · **Date:** 2026-12-10 · **Owner:** nguyenhuuca
**PRD:** [PRD-ai-admin-analytics](../prd/PRD-ai-admin-analytics.md) · **ADR:** [0045](../adr/0045-ai-analytics-read-only-tools.md) · **Spec:** [spec-ai-admin-analytics](../specs/spec-ai-admin-analytics.md) · **Sequence:** [sequence-ai-admin-analytics](../sequence/sequence-ai-admin-analytics.md)

## Goal

Admins ask the video assistant about users, revenue, videos and operations and get correct numbers, through a fixed catalogue of read-only tools (no text-to-SQL), offered and checked server-side for ADMIN/SUPER_ADMIN only.

## Current state (checked 2026-12-10)

- Chat path: `AiChatController` → `AiChatServiceImpl.stream` (flag, quota, lock, retrieval, `AiChatPrompt`, `OpenAiClient.streamChat`, `MarkerStream`, `VideoMarkerParser`, usage). `streamChat` parses only text deltas; no tool support.
- Admin check exists as `AiChatQuotaService.isExempt` (private) on `UserDetailDto.role`.
- Data: `users` (no last-login column), `payment_orders` (`paid_amount`, `paid_at`, `type` DONATION/PREMIUM, `status`), `payment_transactions` (`match_status`), `video_sources` (`view_count` all-time only), `watch_history` (one row per user and video), `video_reactions`, `video_comments`, `job_run`, `app_report`, `ai_chat_usage`. Existing range indexes cover payments, jobs, comments.
- Row counts are small (6 users, 74 watch rows, 420 job runs); no index needed for v1.
- OpenAI streamed tool calls arrive as `choices[0].delta.tool_calls[]` (index, id, function name and argument fragments), ending with `finish_reason: "tool_calls"`; results go back as `role: tool` messages with `tool_call_id` (verified in the OpenAI API reference via Context7).

## Decisions

| # | Decision | Why |
|---|----------|-----|
| D1 | Non-admins keep the current path (no tools) | No regression or latency change for users; Rule 1 holds by construction |
| D2 | Admin turns keep retrieval and add tools (no `search_videos` tool) | Video questions stay one round; analytics adds rounds only when needed |
| D3 | Streamed tool calls, max 4 calls / 3 rounds, last round `tool_choice: none` | Bounded cost and latency (Rule 4) |
| D4 | One `AdminAnalyticsTools` class + `AdminAnalyticsRepository` (native aggregates) | Single place to review data exposure (ADR-0045) |
| D5 | Tool results are records; a test scans them for forbidden field names | Rule 2 enforced mechanically |
| D6 | Per-period views from `watch_history` | No time-series view table; documented in the tool description |
| D7 | Kill switch `AI_ANALYTICS_ENABLED` | Turn tools off without a deploy |

## Architecture

See the sequence diagrams. New: `OpenAiClient.streamChat(..., tools, toolChoice)` + `ChatResult.toolCalls`; `service/aichat/analytics/{AdminAnalyticsTools, AnalyticsToolCatalog, AnalyticsArgs, result records}`; `repo/AdminAnalyticsRepository`; loop in `AiChatServiceImpl`; `status` SSE event; webapp table rendering and admin starters.

## Tasks

| ID | Task | Acceptance | Size (LOC) | Depends on |
|----|------|-----------|-----------|-----------|
| AA-1 | **OpenAI streamed tool calls**: `streamChat` overload with `tools` (JSON schema list) and `toolChoice`; accumulate `delta.tool_calls` by index; `ChatResult.toolCalls` (`id`, `name`, `arguments`); `ChatMessage` supports assistant `tool_calls` and `tool` role with `tool_call_id`; first-token watchdog also satisfied by a tool-call delta | HttpServer tests: fragments joined in order for 2 parallel calls; `finish_reason tool_calls` returned; text-only stream unchanged; request body contains `tools` and `tool_choice` only when given; existing tests green | ~180 | — |
| AA-2 | **Analytics repository + tools**: `AdminAnalyticsRepository` (one native aggregate query per tool, 2 s `statement_timeout` via `SET LOCAL` in a read-only transaction); `AdminAnalyticsTools` with the 10 tools of spec FR-4, typed argument records, validation (dates, ≤ 366 days, enums, limit 1..20), `{"error":code}` results, role re-check, audit line + `ai.analytics.tool.calls` counter; `AnalyticsToolCatalog` builds the OpenAI tool schemas | Unit tests per tool (args → query params → result shape); invalid args return error codes without a query; non-admin call rejected without a query; forbidden-field scan over all result records; SQL checked on a throwaway pgvector copy of prod (counts match hand SQL); `mvn verify` ≥ 90 % | ~400 | — |
| AA-3 | **Chat loop for admins**: in `AiChatServiceImpl`, admin + kill switch on → analytics system note (today in VN, rules) + tools; loop rounds (Rule 4), `status` event before each tool, tool messages appended, usage summed over rounds, marker/cards on the final text, cancel between rounds; non-admin path untouched | Tests with a fake client: one-round analytics answer; cap → last round `none`; bad args then retry; non-admin request body has no `tools`; forged tool call on a non-admin turn runs nothing; abort between rounds stops the loop and releases the lock; video cards still work for admins | ~250 | AA-1, AA-2 |
| AA-4 | **Webapp**: `useAiChat` handles `status`; panel shows "Đang lấy số liệu…"; `AiChatMessage` renders Markdown tables as React elements (text cells only); admin starters when `quota.exempt`; i18n vi/en | Vitest: table renders, `<b>` in a cell stays text; status line shows then clears; starters only for exempt; lint + build pass | ~180 | — (contract from spec) |
| AA-5 | **Rollout + verify (ops)**: push AA-1…AA-4 (owner approval per push); `AI_ANALYTICS_ENABLED=true`; owner asks the PRD questions in the browser; compare 5 answers with DataGrip SQL; Grafana panel for `ai.analytics.tool.calls`; docs: ADR-0045 → Accepted, tracking, explainer note | AC-1…AC-3 match SQL; no tools in non-admin request (log check); p95 ≤ 8 s on 10 admin questions; docs updated | ~40 | AA-3, AA-4 |

### Dependency graph

```
AA-1 ─┐
      ├─► AA-3 ─┐
AA-2 ─┘         ├─► AA-5
AA-4 ───────────┘
```

AA-1, AA-2 and AA-4 can run in parallel; each merges to `main` on its own (AA-2 and AA-4 add unused code until AA-3 wires them).

## Risks

| Risk | Mitigation |
|------|-----------|
| Model picks the wrong tool or period | Tool descriptions with examples; results carry the resolved period; owner spot checks (AA-5) |
| Streamed tool-call format differs from the docs | AA-1 tests on recorded chunk shapes; one real call on prod with the owner before enabling |
| A future tool leaks personal data | Forbidden-field scan test runs on every result record |
| Latency of extra rounds | Only analytics questions pay it; cap of 3 rounds |

## Out of scope

Text-to-SQL, write actions, charts, per-person drill-down, scheduled reports, CONTRIBUTOR access, a time-series view table.
