# PRD: AI Video Chat (find videos by conversation)

<!--
Product Requirements Document
Filename: docs/prd/PRD-ai-video-chat.md
Owner: Architect (/architect)
Handoff to: Architect (/architect), UI/UX Designer (/ui-ux-designer)
Related Skills: scope, planning-artifacts
-->

## Overview

**Status:** Draft
**Author:** Funny Movies owner (scoped with Claude Code, `/scope`)
**Date:** 2026-12-08
**Version:** 1.0
**Tracking:** `docs/tracking.md` row "AI Video Chat" (to add on approval)
**PR-FAQ:** N/A (medium feature; owner-scoped)
**Stakeholders:** Owner (product, engineering, operations)

A chat panel where a signed-in viewer describes what they want to watch in their own words ("short funny cat videos", "something to relax before sleep") and the assistant answers with a short reply plus playable video cards from the Funny Movies catalog. Answers stream in as they are written and the conversation keeps context inside the session ("shorter ones", "another one").

## Problem Statement

Viewers can only find videos by scrolling the feed, browsing categories/collections on Explore, or typing exact words in search. People usually know the *kind* of video they want (mood, topic, length) rather than its title, and the catalog's titles are short and mixed-language (Vietnamese, Chinese, English), so keyword search misses most of what they mean. A viewer who doesn't find something quickly leaves.

### Evidence

**Quantitative Evidence**:
- The catalog is small today (70 `video_sources` rows) but grows through YouTube/Facebook import and Google Drive sync; titles alone are a weak search signal (many are one short phrase, some in Chinese).
- Watch history shows how people watch today: the feed and Explore drive almost all views (`video-stream/list` is by far the most requested API); there is no intent-based entry point.
- Payments, history and suggestions already exist, so the missing piece is discovery, not account features.

> **Assumption:** no direct measurement of "searched but found nothing" exists yet; FR-9 adds the events needed to measure it.

**Qualitative Evidence**:
- Owner observation: viewers describe videos by mood/topic ("video hài về mèo") rather than title.
- Conversational assistants (ChatGPT-style) set the expectation that you can ask in plain language and refine with follow-ups.

## Goals & Success Metrics

| Goal | Metric | Target |
|------|--------|--------|
| Chat leads to watching | Sessions with ≥ 1 suggested video opened / chat sessions | ≥ 40 % within 4 weeks of launch |
| Fast enough to feel live | Time to first streamed token (server, p95) | ≤ 2 s |
| | Full answer with video cards (p95) | ≤ 5 s |
| Answers stay inside the catalog | Suggested videos that are playable (PUBLISHED, not HIDDEN) | 100 % (enforced in code) |
| Cost under control | OpenAI spend (chat + embeddings) per month | ≤ the monthly cap (`AI_CHAT_MONTHLY_BUDGET_USD`) |
| Reliable | Chat requests ending in an error | < 2 % |

> **Assumption:** monthly cap ≈ 10 USD to start; the owner adjusts it in config.

## User Stories

### Signed-in viewer

- As a signed-in viewer, I want to type what I feel like watching so that I get matching videos without knowing their titles.
- As a viewer, I want to refine with a follow-up ("shorter", "another one", "not cats") so that I don't have to restate everything.
- As a viewer, I want each suggestion as a card I can tap to play so that I go from chat to video in one step.
- As a viewer, I want the answer to appear as it is written so that I am not staring at a spinner.
- As a viewer, I want to know when I've used my daily chat allowance so that I understand why it stopped.

### Guest and non-targeted users (v1)

- During the admin-only rollout, guests and users outside the flag target do not see the chat; the owner widens the Harness target when the feature is ready for everyone.

### Admin / owner

- As the owner, I want a daily per-user limit and a monthly spend cap so that a bug or abuse cannot run up the OpenAI bill.
- As the owner, I want new, edited, hidden and deleted videos reflected in chat results automatically so that I never have to re-index by hand.
- As the owner, I want a one-off backfill (and a re-index action in Admin) for existing videos so that the whole catalog is searchable from day one.

## Requirements

### Functional Requirements

| ID | Requirement | Priority | Notes |
|----|-------------|----------|-------|
| FR-1 | Chat panel in the webapp (desktop: side panel / dialog; mobile: full-screen sheet), opened from the top bar / bottom nav | Must Have | Design spec via `/ui-ux-designer`; TikTok Sans, existing design tokens |
| FR-2 | `POST` chat endpoint for signed-in users the Harness flag `ai_video_chat_enabled` targets; targets are emails listed on Harness (the JWT email is the target identifier; no role check in the app); v1 = the admin accounts; others get 403 and see no chat button | Must Have | Rollout widened later on Harness without a deploy |
| FR-3 | Streamed answer over SSE: text deltas, then a final event with the suggested video ids | Must Have | Reuse the SSE patterns already used for notifications |
| FR-4 | Retrieval: embed the user message (plus a short summary of the session context) with OpenAI embeddings, find the top-k nearest videos with **pgvector**, pass only those candidates (id, title, description) to the chat model | Must Have | k ≈ 8–12 |
| FR-5 | The model may only suggest ids from the candidate list; the server drops any id not in it and re-checks each video is PUBLISHED and not HIDDEN before sending cards | Must Have | Prevents invented videos and leaks of hidden ones |
| FR-6 | Session context: the client sends the last N turns (no server-side chat storage in v1); server caps turns and characters | Must Have | > **Assumption:** N = 6 turns, 2,000 chars per message |
| FR-7 | Embeddings stored in a `vector` column (or side table) next to `video_sources`, kept in sync on create / title-or-description edit / visibility or status change / delete, after commit | Must Have | Liquibase migration in `api/src/main/resources/db/changelog/sql/` |
| FR-8 | Backfill job for existing videos + Admin "re-index" action (all or one video); idempotent, rate-limited, resumable | Must Have | Scheduled via `AppScheduler` / job registry |
| FR-9 | Usage limits: per-user daily message limit; global monthly spend cap that turns the feature off with a friendly message when reached | Must Have | > **Assumption:** 20 messages/user/day |
| FR-10 | Video cards in the chat use the existing video DTO (thumbnail, title, duration, views) and open the player route `/v/{id}` | Must Have | Same watched badges as the feed |
| FR-11 | Measurement events: chat session started, message sent, suggestion shown, suggestion opened (with video id), limit reached | Should Have | Logged as structured lines for the Grafana Business Stats board (log lines are a contract) |
| FR-12 | Bilingual UI (vi/en via i18next); the assistant answers in the language the user writes in | Should Have | |
| FR-13 | "New chat" button clears the session context | Should Have | |
| FR-14 | Suggested starter prompts on an empty chat ("Video hài ngắn", "Thư giãn trước khi ngủ") | Nice to Have | |

### Non-Functional Requirements

| ID | Requirement | Target |
|----|-------------|--------|
| NFR-1 | Performance | First token p95 ≤ 2 s; full answer p95 ≤ 5 s; vector search ≤ 50 ms at 10,000 videos |
| NFR-2 | Availability | A chat or OpenAI failure never affects feed, playback or payments; chat degrades to a clear error message |
| NFR-3 | Security | JWT required; per-user rate limit (`@RateLimited`) + daily quota; input length caps; system prompt treats user text and video metadata as data (prompt-injection hardening); no secrets or PII sent to OpenAI beyond the message text and public video metadata |
| NFR-4 | Cost | Monthly spend cap enforced server-side from token usage returned by the API; embeddings computed once per video change, not per request (except the query embedding) |
| NFR-5 | Resources | Fits the current VM (1 vCPU / 2 GB): no new service; the chat path holds no DB connection while waiting on OpenAI; bounded concurrent chat streams |
| NFR-6 | Privacy | Chat text not stored server-side in v1 (logs keep only ids, lengths, token counts and timings) |
| NFR-7 | Observability | Micrometer timers for retrieval, first token, total; counters for limits hit, OpenAI errors, spend |

## Scope

### In Scope

- Chat panel (desktop + mobile) for signed-in users, guest sign-in prompt.
- Streamed answers (SSE) with playable video cards from the catalog.
- Context within the current chat session (client-held, capped).
- Semantic retrieval: OpenAI embeddings stored in **pgvector** in the existing PostgreSQL, synced on every catalog change; backfill job and Admin re-index.
- Daily per-user limit, monthly spend cap, measurement events and metrics.

### Out of Scope

- Saving chat history across reloads or devices (v2).
- Personalisation from watch history, reactions or likes (v2).
- Understanding video content: transcripts, frames, summaries, Q&A about a video (v2).
- Voice input / output.
- Guest access to chat; Premium-only tiers or different limits per plan.
- Admin analytics UI for chat (Grafana covers v1).
- A separate vector database (ChromaDB, Qdrant…): pgvector chosen to avoid a new service on the VM.

## Dependencies

| Dependency | Owner | Status | Risk |
|------------|-------|--------|------|
| OpenAI API (chat completions + `text-embedding-3-small`), existing `GPT_KEY` | Owner | Key exists (`ChatGptServiceImpl`) | Med (cost, rate limits, outage) |
| **pgvector** extension in the production PostgreSQL (container `my-postgres`, PostgreSQL 17) | Owner | Not installed; image must change to one that ships pgvector (e.g. `pgvector/pgvector:pg17-bookworm`) or the extension added to the current image | Med (DB container change on prod: backup + restart) |
| Liquibase migration: `CREATE EXTENSION vector`, embedding column + index (HNSW, cosine) | Engineering | To do | Low |
| Existing SSE infrastructure (notifications stream), JWT filter, `@RateLimited`, nginx `limit_conn` (SSE excluded only for the notifications path) | Engineering | Exists | Med: the chat stream path must be excluded from `limit_conn` like other streams |
| Design spec for the chat panel | `/ui-ux-designer` | To do | Low |
| Tech strategy update + ADR (pgvector as a new data capability; AI chat surface) | `/architect` | To do | Low |

## Risks & Mitigations

| Risk | Likelihood | Impact | Mitigation |
|------|------------|--------|------------|
| OpenAI cost runs away (bug, loop, abuse) | M | H | Per-user daily quota, `@RateLimited`, input caps, server-side monthly cap from reported token usage, alert in Grafana at 80 % |
| Model suggests videos that don't exist or are hidden | M | H | Candidates only from pgvector results; server whitelists ids and re-checks status/visibility before sending cards (FR-5) |
| Prompt injection via user text or video titles/descriptions | M | M | Metadata and user text passed as delimited data; no tools or actions besides choosing ids; output parsed as structured JSON |
| Embeddings drift from `video_sources` (missed update) | M | M | Sync after commit on every write path (same hooks as `FeedCache` invalidation); nightly check re-embeds rows whose text hash changed |
| Changing the Postgres image on prod breaks the DB | L | H | Full backup first (existing backup job), same major version, test restore, maintenance window |
| Extra load on the 1 vCPU VM (long-lived SSE + JSON) | M | M | Bounded concurrent chats; no DB connection held while streaming; streams excluded from nginx `limit_conn` but capped in the app |
| Latency from VN → OpenAI and Cloudflare | M | M | Stream tokens; send cards in the final event; timeouts and a clear retry message |
| Mixed-language titles give weak embeddings | M | M | Embed title + description; measure hit rate with FR-11 events; v2 adds content understanding |

## Open Questions

- [ ] Exact daily quota and monthly cap (assumed 20 messages/user/day, ≈ 10 USD/month).
- [ ] Chat model choice (cheapest OpenAI model that meets quality; assumed GPT mini family) and embedding dimensions (1,536 for `text-embedding-3-small`).
- [ ] Where the entry point lives on mobile (bottom nav slot vs floating button) — design spec.
- [ ] Should admins be exempt from the daily quota?
- [ ] Keep embeddings in `video_sources` (one column) or a side table `video_embeddings` (model/version, text hash)? To decide in the ADR.

## Appendix

### Mockups/Wireframes

To be produced by `/ui-ux-designer` (`docs/specs/design-spec-ai-video-chat.md`), with Stitch exports in `./artifacts/`.

### Research

- Existing OpenAI integration: `ChatGptServiceImpl` (RestTemplate, chat completions URL from config).
- Catalog entity: `VideoSource` (`title`, `desc`, `visibility`, `status`, `viewCount`).
- Load tests (`docs/reports/load-test-2026-12-03-v48.md`): 1 vCPU is the limit; SSE and long requests must stay bounded; nginx `limit_conn` counts long connections.
- Options considered for vectors: ChromaDB in Docker (extra 200–500 MB RAM, separate backup and sync) vs pgvector (no new service, transactional with `video_sources`) → pgvector (owner decision 2026-12-08).

---

## Approval

| Role | Name | Date | Status |
|------|------|------|--------|
| Product | Owner | | Pending |
| Engineering | Owner | | Pending |
| Design | Owner | | Pending |

---

## Next Steps & Handoffs

After PRD approval:

1. [ ] **Architect Review**: Technical feasibility assessment
   - Trigger: `/architect`
   - Output: ADR (`docs/adr/0044-ai-video-chat-pgvector.md`)

2. [ ] **UI/UX Designer**: Visual design and wireframes
   - Trigger: `/ui-ux-designer`
   - Output: Design Spec (`docs/specs/design-spec-ai-video-chat.md`)

3. [ ] **Engineering Estimate**: Effort estimation and decomposition
   - Trigger: `/spec` (spec + sequence diagrams `docs/sequence/sequence-ai-video-chat.md`), then `/swarm-plan`
   - Output: Implementation Plan (`docs/plans/plan-ai-video-chat.md`)

4. [ ] **Track it**: add the feature row to `docs/tracking.md`
   - Then decompose: `/swarm-plan docs/prd/PRD-ai-video-chat.md`

**Related Artifacts**:
- ADR: (after architect review)
- Design Spec: (after designer review)
- Implementation Plan: (after decomposition)

---

## Version History

| Version | Date | Author | Changes |
|---------|------|--------|---------|
| 1.0 | 2026-12-08 | Owner + Claude Code (`/scope`) | Initial draft: OpenAI chat + embeddings, pgvector in the existing PostgreSQL, signed-in users, streamed answers with video cards |
