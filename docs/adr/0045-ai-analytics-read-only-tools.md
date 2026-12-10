# ADR-0045: AI Admin Analytics Reads Data Only Through Fixed Read-Only Tools

## Metadata

**Status:** Accepted · **Date:** 2026-12-09 · **Deciders:** nguyenhuuca · **Tags:** ai, security, privacy, data-access
**Related PRD:** [PRD-ai-admin-analytics](../prd/PRD-ai-admin-analytics.md) · **Related:** [ADR-0044](0044-ai-video-chat-pgvector.md) · **Supersedes:** N/A · **Superseded By:** N/A

**Tech Strategy:** ✅ Follows the golden path (OpenAI via `OpenAiClient`, Spring repositories, no raw SQL in the service layer). Adds a rule: an LLM never receives free-form database access.

---

## Context

- The AI Video Chat will answer admin questions about users, revenue, videos and operations (PRD-ai-admin-analytics).
- The data lives in the production PostgreSQL: `users` (email in `user_name`, password hash, MFA secret, role, premium), `payment_orders` (donor name, message, amounts), `payment_transactions` (masked account numbers, bank references), `watch_history`, `video_reactions`, comments, `job_run`, reports, `ai_chat_usage`.
- The model is OpenAI (external). Anything given to the model leaves the system (security rule "No Silent External Data Routing").
- Users and video titles are untrusted text that the model reads (prompt injection surface).
- The DB runs on 1 vCPU; an expensive query slows the whole app (load tests 2026-12).
- The repo is public, the app is single-tenant, and the owner is the main admin.

## Decision Drivers

1. **No personal data to OpenAI**, and nothing a non-admin can reach.
2. **Correct numbers**: the same query logic the admin pages would use, under test.
3. **Bounded load** on the single-vCPU database.
4. **Resistance to prompt injection**: a malicious title or question must not widen what is read.
5. Enough flexibility to answer the owner's routine questions without a code change for each phrasing.

## Considered Options

### Option 1: Text-to-SQL (model writes SQL, server runs it read-only)

| Pros | Cons |
|------|------|
| Answers almost any question | The model can select `user_name`, `mfa_secret`, donor messages… and send them to OpenAI; a read-only role does not stop reading |
| No new code per question | Prompt injection can steer it to sensitive tables |
| | Wrong SQL returns confident wrong numbers; hard to test |
| | Unbounded scans/joins on the 1 vCPU DB |

### Option 2: SQL only on curated aggregate views

A DB role that can read only views without sensitive columns; the model writes SQL against them.

| Pros | Cons |
|------|------|
| Sensitive columns unreachable | Views + grants + a second DB role to maintain; Liquibase changes for every view |
| More flexible than fixed tools | Still model-written SQL: correctness and load risks remain |
| | Aggregation level is still up to the model (it can group by user id and reconstruct individuals) |

### Option 3: Fixed read-only tools (function calling)

The server exposes a catalogue of typed functions (`user_stats`, `revenue`, `top_videos`, `job_runs`, …). Each is ordinary repository code returning aggregates; the model chooses the tool and parameters and explains the result.

| Pros | Cons |
|------|------|
| Only aggregates and public video metadata ever reach the model | Questions outside the catalogue get "I can't answer that yet" |
| Each tool is tested; numbers match the admin pages | New questions need a new tool (small code change) |
| Parameters validated (date ranges, enums, limits); each tool one indexed query | Slightly more latency (tool round trip) |
| Admin check per tool call on the server; the tool list itself depends on role | |
| Injection cannot add data access: the set of reachable data is fixed in code | |

## Decision Outcome

**Chosen Option:** Option 3 — fixed read-only tools

**Rationale:** It is the only option that meets drivers 1, 2 and 4 by construction; driver 3 follows from date-bounded, indexed queries per tool. The accepted trade-off is driver 5: coverage grows by adding tools, which is cheap (one repository query + a schema + a test). Option 2 was the closest alternative but keeps model-written SQL and its correctness/load risks for little gain at this scale.

### Rules that follow

- No LLM gets a SQL, shell, HTTP or file tool on production data.
- Every analytics tool: read-only, aggregates only (no emails, names, donor messages, IPs, tokens), date range ≤ 366 days, row limit ≤ 20, server-side role check (ADMIN/SUPER_ADMIN), audit-logged.
- Tool results are data for the model, never instructions; the chat renders model output as plain text.

### Quantified Impact

| Metric | Before | After | Notes |
|--------|--------|-------|-------|
| Personal data sent to OpenAI | n/a | 0 fields | enforced by tests on every tool result type |
| Queries per analytics answer | n/a | ≤ 4 | FR-7 loop limit |
| Query time per tool | n/a | ≤ 200 ms | date-bounded, indexed |

### Amendment 2026-12-10: a docs-search tool for every chat user

PRD-ai-help-docs adds `search_help(query)`. It reads only the published help docs (`help_chunks`, built from `docs/help/`), never business data, so it may be offered to every chat user. The audience filter (`all` for users, `all` + `admin` for ADMIN/SUPER_ADMIN) is taken from the JWT role in SQL, never from model arguments. Non-admins get exactly this one tool; the analytics tools stay admin-only.

## Consequences

**Positive:** predictable data exposure; testable numbers; reuses repository patterns; admin-only is enforced in two places.
**Negative:** a catalogue to maintain; some questions answered "not yet".
**Risks:** a future tool returning per-person rows by mistake → review checklist item + a test that scans tool DTOs for forbidden fields.

## Validation

- [ ] Test: tool result DTOs contain no email/name/message/IP/token fields
- [ ] Test: non-admin chat never receives analytics tools; a forged analytics tool call is rejected
- [ ] Every tool query ≤ 200 ms on prod data (EXPLAIN on a scratch copy)
- [ ] Security review of the tool catalogue before rollout

## Links

- [PRD: AI Admin Analytics](../prd/PRD-ai-admin-analytics.md)
- [ADR-0044: video embeddings in pgvector](0044-ai-video-chat-pgvector.md)
- `.claude/rules/security.md` (Data Routing, Untrusted Content)

## Changelog

| Date | Author | Change |
|------|--------|--------|
| 2026-12-09 | nguyenhuuca + Claude Code | Initial draft: fixed read-only tools chosen over text-to-SQL and SQL on curated views |
| 2026-12-10 | nguyenhuuca + Claude Code | Accepted: AA-1…AA-4 live; 10 tools, each query < 75 ms on prod; admin answers matched SQL (sign-ups, November donations 7 / 2,650,000 VND, top 5 views, failed jobs) |
