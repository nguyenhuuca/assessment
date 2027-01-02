# PRD: AI Admin Analytics (ask the video assistant about users, revenue, videos and operations)

<!--
Product Requirements Document
Filename: docs/prd/PRD-ai-admin-analytics.md
Owner: Architect (/architect)
Handoff to: Architect (/architect), UI/UX Designer (/ui-ux-designer)
-->

## Overview

**Status:** Draft
**Author:** Funny Movies owner (scoped with Claude Code)
**Date:** 2026-12-09
**Version:** 1.0
**Tracking:** `docs/tracking.md` row "AI Admin Analytics" (to add on approval)
**PR-FAQ:** N/A (extension of AI Video Chat)
**Stakeholders:** Owner (admin, product, operations)

The AI Video Chat (PRD-ai-video-chat) learns a second skill: admins ask in plain language about the business — "bao nhiêu user mới tuần này?", "doanh thu donation tháng 11?", "top 5 video tuần này", "job nào lỗi hôm qua?" — and the assistant answers with numbers, short tables and a one-line interpretation. Same chat panel; the assistant decides whether a message is a video search or an analytics question. Analytics answers are **admin-only, enforced on the server by role**.

## Problem Statement

The admin page shows a handful of fixed counters (total videos/users, pending, flagged, comments, file size; payment summary with 30-day donation/premium). Anything else — trends, comparisons between periods, "which videos grew this week", "how many orders are stuck", "what failed last night" — means opening several tabs, reading tables, or querying the database by hand from DataGrip. The owner wants to ask and get the number.

### Evidence

**Quantitative Evidence**:
- Admin stats today: 7 counters in `AdminStatsDto`, 7 in `AdminPaymentSummaryDto`; no time ranges beyond "30 days", no comparisons.
- The owner regularly opens DataGrip on prod (port 5432 kept open for it) to answer ad-hoc questions.

**Qualitative Evidence**:
- Owner request (2026-12-09): "không chỉ tìm video, mà muốn có chức năng thống kê, có thể hỏi bất kỳ gì liên quan đến quản trị, thống kê người, doanh thu của funny-app".

## Goals & Success Metrics

| Goal | Metric | Target |
|------|--------|--------|
| Answers the owner's routine questions | Share of admin analytics questions answered with data (not "I can't") over the first 2 weeks | ≥ 80 % |
| Correct numbers | Spot checks against SQL in DataGrip | 100 % match on 20 sampled answers |
| No data leaks | Personal data (emails, names, payment details of a person) sent to OpenAI or shown to non-admins | 0 |
| Fast enough | Analytics answer total time p95 | ≤ 8 s (tool round trip included) |
| Cost bounded | Counted in the existing AI chat monthly cap | within cap |

## User Stories

### Admin / super admin

- As an admin, I ask "có bao nhiêu user mới 7 ngày qua, so với tuần trước?" and get both numbers and the change.
- As an admin, I ask "doanh thu donation và premium tháng này" and get totals by type, number of paid orders, and how many are pending/underpaid.
- As an admin, I ask "top 10 video tuần này theo lượt xem" and get a short table with links to the videos.
- As an admin, I ask "job nào chạy lỗi 24h qua?" or "có bao nhiêu báo lỗi đang mở?" and get the list.
- As an admin, I ask a follow-up ("còn tháng trước?") and the assistant keeps the context.
- As an admin, I can still ask for videos in the same chat.

### Non-admin user with chat access

- As a regular user with the chat flag, an analytics question is politely refused ("chỉ quản trị viên mới xem được thống kê"); no data is fetched.

## Requirements

### Functional Requirements

| ID | Requirement | Priority | Notes |
|----|-------------|----------|-------|
| FR-1 | Same chat endpoint; the model decides per message between video search and analytics by calling tools (OpenAI function calling) | Must Have | Video search becomes one tool too |
| FR-2 | Analytics tools are offered to the model **only when the caller has role ADMIN/SUPER_ADMIN** (checked server-side); for others the tool list contains video search only | Must Have | Harness flag still gates the chat itself |
| FR-3 | Read-only tool catalogue v1 (fixed server code, parameters validated, results are aggregates): **Users** — `user_stats(from,to,granularity)` (new sign-ups, by role, premium active, locked/deleted counts), `active_users(from,to)` (distinct users with watch/reaction/comment activity); **Revenue** — `revenue(from,to,type,granularity)` (paid amount by DONATION/PREMIUM), `order_stats(from,to)` (counts by status, underpaid, unmatched transactions); **Videos** — `top_videos(from,to,metric,limit≤20)` (views/likes/comments/watch time), `video_stats(from,to)` (new videos, by status/visibility, HLS ready, storage), `recent_videos(from?,to?,limit≤20)` (newest uploads); **Operations** — `job_runs(from,to,result)`, `report_stats(from,to)`, `comment_moderation(from,to)`, `ai_chat_usage(from,to)` | Must Have | Each tool ≤ 1 SQL query on indexed columns; max range 366 days; default "last 30 days" |
| FR-4 | Tool results never contain personal data: no emails, user names, payment donor names/messages, IPs. Videos are referenced by id + title (public data) | Must Have | Enforced in the tool code and tested |
| FR-5 | Answers: short text + optional compact table; numbers formatted vi/en; video ids rendered as cards/links | Must Have | Reuse chat panel rendering |
| FR-6 | Every analytics tool call is audit-logged (admin user id, tool, parameters, row count, ms) | Must Have | `@AuditLog`-style structured line |
| FR-7 | Tool-calling loop: at most 4 tool calls per message, then the model must answer | Must Have | Bounds cost and latency |
| FR-8 | Relative dates resolved in Asia/Ho_Chi_Minh ("tuần này", "tháng trước", "hôm qua") | Should Have | Server passes "today" to the model |
| FR-9 | Starter prompts for admins ("User mới 7 ngày qua", "Doanh thu tháng này", "Job lỗi hôm qua") | Nice to Have | |

### Non-Functional Requirements

| ID | Requirement | Target |
|----|-------------|--------|
| NFR-1 | Performance | Each tool ≤ 200 ms on prod data; answer p95 ≤ 8 s |
| NFR-2 | Security | Role check on the server for every analytics tool call (defence in depth: tool not offered + call rejected); no free-form SQL; parameters validated (dates, enums, limits) |
| NFR-3 | Privacy | Only aggregates and public video metadata leave the system (to OpenAI); documented in the data-routing inventory |
| NFR-4 | Load | No new indexes required where existing ones cover the queries; otherwise added by Liquibase; queries bounded by date range |
| NFR-5 | Cost | Counted in the existing AI chat monthly cap; analytics answers typically 1–2 tool calls |

## Scope

### In Scope

- Tool calling in `OpenAiClient` (streamed), video search as a tool, the analytics tool catalogue above, admin-only enforcement, audit log, compact tables in the chat panel, vi/en.

### Out of Scope

- Free-form SQL / text-to-SQL (ADR-0045).
- Write actions (ban user, refund, re-run job) — read-only in v1.
- Charts/graphs in the chat (tables only in v1).
- Per-person drill-down ("show me orders of user X") — aggregates only.
- Scheduled reports / email digests.

## Dependencies

| Dependency | Owner | Status | Risk |
|------------|-------|--------|------|
| AI Video Chat (OpenAiClient, chat panel, quota, flag) | Engineering | Live 2026-12-09 | Low |
| OpenAI function calling with streaming (chat completions `tools`) | OpenAI | Available | Med (format details; verify with docs before coding) |
| Data sources: `users`, `payment_orders`, `payment_transactions`, `video_sources`, `watch_history`, `video_reactions`, `video_comments`, `job_run`, `app_reports`, `ai_chat_usage` | Engineering | Exist | Low |
| ADR-0045 (tools, not text-to-SQL) | Owner | Proposed | Low |

## Risks & Mitigations

| Risk | Likelihood | Impact | Mitigation |
|------|------------|--------|------------|
| A non-admin gets analytics data | L | H | Tools not offered + server role check on each call + tests |
| Personal data sent to OpenAI | M | H | Tools return aggregates only; test asserts no email/name fields in any tool result |
| Model misreads numbers or periods | M | M | Tools return labelled values with the exact period; answer cites the period; spot checks |
| Heavy queries on the 1 vCPU DB | L | M | Date-bounded, indexed, ≤ 1 query per tool, statement timeout 2 s |
| Prompt injection via video titles in results | L | M | Results passed as tool data, model has no write tools; plain-text rendering |
| No "last login" column → "active users" ambiguity | M | L | Define active = any watch/reaction/comment in the period (documented in the tool description) |

## Open Questions

- [ ] Should CONTRIBUTOR see operations stats (reports/jobs) but not revenue? (v1: ADMIN/SUPER_ADMIN only)
- [ ] Show revenue in VND only, or also USD estimates? (v1: VND)
- [ ] Do we need CSV export of a table answer? (v1: no)

---

## Approval

| Role | Name | Date | Status |
|------|------|------|--------|
| Product | Owner | | Pending |
| Engineering | Owner | | Pending |

---

## Next Steps & Handoffs

1. [ ] ADR-0045: LLM data access through fixed read-only tools (no text-to-SQL)
2. [ ] `/spec` → `docs/specs/spec-ai-admin-analytics.md` + `docs/sequence/sequence-ai-admin-analytics.md`
3. [ ] `/swarm-plan` → `docs/plans/plan-ai-admin-analytics.md`
4. [ ] Track it in `docs/tracking.md`

---

## Version History

| Version | Date | Author | Changes |
|---------|------|--------|---------|
| 1.0 | 2026-12-09 | Owner + Claude Code | Initial draft: tools (not SQL), users/revenue/videos/operations, same chat panel, admin-only by server role |
