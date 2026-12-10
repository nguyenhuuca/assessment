# Plan: AI Help Docs

**Status:** Done (2026-12-10) · **Date:** 2026-12-10 · **Owner:** nguyenhuuca
**PRD:** [PRD-ai-help-docs](../prd/PRD-ai-help-docs.md) · **Sequence:** [sequence-ai-help-docs](../sequence/sequence-ai-help-docs.md) · **ADR:** [0044](../adr/0044-ai-video-chat-pgvector.md), [0045 amendment](../adr/0045-ai-analytics-read-only-tools.md)

## Goal

Vietnamese help docs for every user feature, admin screen and business workflow, chunked and embedded in pgvector, searched by the AI assistant through a `search_help` tool with an audience filter.

## Decisions

| # | Decision | Why |
|---|----------|-----|
| D1 | Source of truth `docs/help/*.md`; Maven copies it into the jar as `help/` resources; mkdocs shows it under "Help" | One copy for humans, the site and the AI |
| D2 | Front matter per file: `title`, `audience: all|admin`, `keywords`; workflow docs that touch admin steps are `admin` | Audience filter is per file, simple to review |
| D3 | Chunk by `##`/`###`, ≤ ~1,500 chars, one-paragraph overlap; embedded text = title + heading path + body | Headings are natural answer units; the path gives context to short sections |
| D4 | Table `help_chunks` (own table, not `video_embeddings`); same model and dimensions; HNSW cosine | Different lifecycle and filter; video retrieval stays unchanged |
| D5 | Sync = hash diff on startup (async) and inside the existing embedding job; removed chunks deleted | Cheap, idempotent, no manual step after deploy |
| D6 | `search_help` is a tool for every chat user; non-admins get only this tool, admins get it plus the analytics tools | Extra round only for how-to questions; video answers stay one round |
| D7 | Audience from the JWT role in SQL (`audience IN (...)`), never from model arguments | Admin docs cannot leak through prompt tricks |
| D8 | Similarity floor (cosine distance ≤ 0.6, tuned on the sample set) and top 5 | Avoids answering from unrelated chunks |

## Doc set (v1, about 25 files)

- **User (`audience: all`):** tổng quan; đăng nhập và tài khoản (magic link, mật khẩu, MFA); xem video (feed, player, HLS, chất lượng); khám phá và tìm kiếm; thư viện và bộ sưu tập; lịch sử xem và xem tiếp; reaction, bình luận, chia sẻ; đề xuất video; ủng hộ và Premium; thông báo; cài đặt; trợ lý AI; báo lỗi.
- **Admin (`audience: admin`):** tổng quan quản trị; quản lý video (duyệt, ẩn, ưu tiên, sửa); import video (Drive sync, YouTube, import jobs, HLS); duyệt đề xuất video; quản lý tài khoản; thanh toán và đối soát; kiểm duyệt bình luận; báo lỗi và GitHub issue; job định kỳ; trợ lý AI cho quản trị (thống kê, re-index).
- **Workflows:** thanh toán chuyển khoản → webhook SePay → đối soát (admin); Drive → import → HLS (admin); báo lỗi → GitHub issue → đóng (admin); đăng nhập bằng magic link (all).

Each doc: what it is, who can use it, where it is in the UI, step-by-step, limits and rules (quotas, sizes, states), common problems. No IPs, hostnames, secrets or vulnerability details.

## Tasks

| ID | Task | Acceptance | Size | Depends on |
|----|------|-----------|------|-----------|
| HD-1 | **User docs** (13 files) written from controllers, services and webapp pages | Every statement traceable to code (file noted in the worker report); front matter valid; mkdocs nav "Help › Người dùng" | ~1,200 lines md | — |
| HD-2 | **Admin docs** (10 files) | Same as HD-1; `audience: admin`; nav "Help › Quản trị" | ~1,000 lines md | — |
| HD-3 | **Workflow docs** (4 files) with Mermaid flows where useful | Same; nav "Help › Workflow" | ~400 lines md | — |
| HD-4 | **Chunk + store + sync**: Maven resource copy of `docs/help` → `help/`; Liquibase `help_chunks` + HNSW; `HelpDocChunker` (front matter, headings, size split, overlap); `HelpDocsService.syncHelp()` (hash diff, embed, upsert, delete, cost on user 0), called at startup (async) and from the embedding job and admin re-index | Chunker unit tests (headings, long sections, overlap, front matter errors); sync tests (only changed chunks embedded, removed deleted); migration text test; SQL checked on a throwaway pgvector copy; `mvn verify` ≥ 90 % | ~350 | — (can merge before docs exist; empty dir = no chunks) |
| HD-5 | **`search_help` tool + chat**: `HelpSearchTool` (embed query, nearest 5 with audience filter from role and distance floor, JSON with section path and text, counter, log ids/scores only); offered to all chat users; non-admin loop reuses AA-3 loop with tools `[search_help]`; system prompt help rules (FR-6); ADR-0045 amendment | Tests: user search filters `all` only; admin gets `all`+`admin`; floor drops weak hits; non-admin request has exactly one tool; admin has 11; empty result → "chưa có trong tài liệu" instruction; video path unchanged | ~250 | HD-4 |
| HD-6 | **Rollout + eval**: push; sync on prod; 20-question sample (10 user, 10 admin) run through the chat; record answers and cited sections; tune the floor; Grafana counter panel; tracking + docs | ≥ 18/20 correct with right section; 0 admin chunks for a user; p95 ≤ 6 s | ~40 | HD-1…HD-5 |

### Dependency graph

```
HD-1 ─┐
HD-2 ─┼──────────────► HD-6
HD-3 ─┘                 ▲
HD-4 ──► HD-5 ──────────┘
```

HD-1, HD-2, HD-3 and HD-4 run in parallel.

## Risks

| Risk | Mitigation |
|------|-----------|
| Docs describe behaviour that is not in the code | Workers cite the code they read; orchestrator spot-checks; owner review before HD-6 |
| Tool round adds latency for every user | Prompt tells the model to call `search_help` only for how-to questions; measure in HD-6 |
| Chunk boundaries cut steps in half | Heading-first chunking plus overlap; eval in HD-6 |

## Out of scope

Technical/ops docs, English docs, screenshots, an in-app help page, editing docs from the admin UI.
