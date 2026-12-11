# PRD: AI Help Docs (ask the assistant how Funny App works)

<!--
Product Requirements Document
Filename: docs/prd/PRD-ai-help-docs.md
Owner: Architect (/architect)
Handoff to: Builder (/builder)
-->

## Overview

**Status:** Shipped (2026-12-10)
**Author:** Funny Movies owner (scoped with Claude Code)
**Date:** 2026-12-10
**Version:** 1.0
**Tracking:** `docs/tracking.md` row "AI Help Docs"
**Related:** PRD-ai-video-chat, PRD-ai-admin-analytics, ADR-0044 (pgvector), ADR-0045 (read-only tools)

A set of Markdown help documents describes every user feature, every admin screen and the main business workflows of Funny App. The documents are split into chunks, embedded with OpenAI and stored in pgvector. When someone asks the existing AI assistant "làm sao để ủng hộ?", "Premium có gì?", "duyệt video thế nào?", the assistant searches these chunks through a `search_help` tool and answers from them, naming the section it used. Users see only user-facing sections; admins also see admin and workflow sections.

## Problem Statement

The app has many features (passwordless login and MFA, Explore, collections, history, comments, suggestions, donations and Premium, notifications, reports, the AI chat) and a large admin area (video moderation, imports, payments, jobs, reports, comment moderation, AI tools). There is no in-app help: users cannot discover features, and the owner's knowledge of workflows lives in code and in the head of one person. The assistant already answers video and analytics questions; it should also answer "how do I…" questions correctly instead of guessing.

### Evidence

- 27 REST controllers and 17 webapp page groups; `docs/guides/` holds only developer/ops guides, nothing for users.
- Owner request (2026-12-10): full Markdown docs of functions, features and workflows, chunked and embedded, so the AI can answer questions about the web.

## Goals & Success Metrics

| Goal | Metric | Target |
|------|--------|--------|
| Correct help answers | 20 sample questions (10 user, 10 admin) answered correctly and citing the right section | ≥ 18 / 20 |
| No admin leak to users | Admin-only chunks returned to a non-admin | 0 (test + spot check) |
| No invented features | Answers that describe a feature that does not exist | 0 on the sample set |
| Fresh docs | Docs change → chunks re-embedded after deploy | within one sync run (≤ 30 min) |
| Low cost | Embedding the full doc set | < 0.01 USD per full re-embed |

## User Stories

- As a user, I ask "làm sao để lưu video vào bộ sưu tập?" and get the steps.
- As a user, I ask "Premium khác gì tài khoản thường?" and get the answer from the Premium section.
- As a user, I ask about an admin feature and the assistant says it cannot help with that (no admin content returned).
- As an admin, I ask "quy trình đối soát thanh toán SePay chạy thế nào?" and get the workflow with its steps.
- As the owner, I edit a help Markdown file, deploy, and the assistant uses the new text.

## Requirements

### Functional Requirements

| ID | Requirement | Priority |
|----|-------------|----------|
| FR-1 | Help docs in `docs/help/` (Vietnamese, technical terms in English), one file per feature or workflow, YAML front matter `title`, `audience` (`all` or `admin`), `keywords` | Must |
| FR-2 | Docs are also published in mkdocs (section "Help") and packaged into the API jar as classpath resources (single source) | Must |
| FR-3 | Chunker: split by `##`/`###` headings; each chunk = doc title + heading path + section text; long sections split by paragraph to ≤ ~1,500 characters with one-paragraph overlap | Must |
| FR-4 | Table `help_chunks` (source, heading path, part, audience, content, text hash, model, embedding vector(1536)); sync on startup and in the embedding job: embed new or changed chunks, delete chunks whose source or heading disappeared | Must |
| FR-5 | Tool `search_help(query)` offered to every chat user (flag on); server filters by audience from the JWT role (user → `all`; admin → `all` + `admin`); returns top 5 chunks above a similarity floor | Must |
| FR-6 | System prompt: answer how-to questions only from `search_help` results; say "chưa có trong tài liệu" when nothing fits; end with "Nguồn: Funny App" (owner request 2026-12-11: no section paths) | Must |
| FR-7 | Admin re-index endpoint also rebuilds help chunks | Should |
| FR-8 | Measurement: counter `ai.help.search{audience,hit}`; log line with chunk ids and scores (no question text) | Should |

### Non-Functional Requirements

| ID | Requirement | Target |
|----|-------------|--------|
| NFR-1 | Help answer total time p95 | ≤ 6 s (one tool round) |
| NFR-2 | No secrets, hostnames, IPs or vulnerability details in help docs (public repo) | review checklist |
| NFR-3 | Help search query | ≤ 50 ms (pgvector, few hundred rows) |

## Scope

### In Scope
User features, admin screens, business workflows (payments and reconciliation, Drive import to HLS, report to GitHub issue, magic-link login); the chunk + embed + search pipeline; `search_help` for all chat users.

### Out of Scope
Technical/ops docs (architecture, deployment, monitoring); English doc set; screenshots in answers; a separate help page in the webapp; editing docs from the admin UI.

## Dependencies

| Dependency | Status | Risk |
|------------|--------|------|
| pgvector + `OpenAiClient` embeddings (ADR-0044) | Live | Low |
| Tool loop in `AiChatServiceImpl` (AA-3) | Live for admins | Medium: must now run for non-admins too, with only `search_help` |
| ADR-0045 | Accepted | Amendment: a docs-search tool may be offered to every user (it reads only published docs) |

## Risks & Mitigations

| Risk | Likelihood | Impact | Mitigation |
|------|------------|--------|-----------|
| Docs drift from the code | M | M | Docs written from code; plan task checks each doc against controllers/pages; owner review; docs live next to code so PRs can update them |
| Admin content shown to users | L | H | Audience filter in SQL from the JWT role; test |
| Extra latency for every user message (tool round) | M | M | Model calls `search_help` only for how-to questions; video questions stay one round |
| Prompt injection inside docs | L | L | Docs are written by the owner, reviewed in PRs; results are tool data |

## Open Questions

- [x] Source line: plain "Nguồn: Funny App", no section names or links (owner, 2026-12-11)

## Next Steps

1. ADR-0045 amendment (docs-search tool for all users)
2. Sequence diagrams `docs/sequence/sequence-ai-help-docs.md`
3. Plan `docs/plans/plan-ai-help-docs.md`

## Version History

| Version | Date | Author | Changes |
|---------|------|--------|---------|
| 1.0 | 2026-12-10 | Owner + Claude Code | Initial: vi docs for users/admin/workflows, chunk + pgvector, `search_help` for all chat users with audience filter |
