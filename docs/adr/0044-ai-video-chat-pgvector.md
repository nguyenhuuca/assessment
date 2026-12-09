# ADR-0044: Video Embeddings for AI Chat in PostgreSQL with pgvector

## Metadata

**Status:** Accepted (2026-12-09, deployed; owner) · **Date:** 2026-12-08 · **Deciders:** nguyenhuuca · **Tags:** ai, search, database, infrastructure
**Related PRD:** [PRD-ai-video-chat](../prd/PRD-ai-video-chat.md) · **Supersedes:** N/A · **Superseded By:** N/A

**Tech Strategy:** ⚠️ Adds a capability to the Data golden path: "Vector search: pgvector extension in the existing PostgreSQL". No new service; AI provider stays OpenAI (golden path "AI Services: OpenAI ChatGPT API").

---

## Context

- The AI Video Chat feature (PRD) answers "find me a video like …" from the Funny Movies catalog. The model must only suggest videos that exist and are playable, so the server first selects **candidates** and the model chooses among them.
- Keyword search (`LIKE` on title) misses intent: titles are short and mixed-language (Vietnamese, Chinese, English). Retrieval therefore uses **embeddings** of title + description (OpenAI `text-embedding-3-small`, 1,536 dimensions) and nearest-neighbour search.
- Catalog size: 70 `video_sources` rows today; growth through YouTube/Facebook import and Drive sync. Planning horizon: up to ~10,000 videos.
- Production is one VM (1 vCPU / 2 GB) running Spring Boot, nginx and PostgreSQL 17.5 in the Docker container `my-postgres` (image `postgres:17`). Load tests (Runs 5–10) show CPU is the limit and 480–800 MB of RAM is free under load; Postgres already holds every other piece of state and is backed up daily/weekly/monthly to Google Drive by the app's backup jobs.
- Every write path that changes what a video shows (create, title/description edit, status/visibility change, delete, HLS changes) already calls `FeedCache.invalidate()` / its listeners after commit; embeddings must follow the same paths.
- The owner first proposed ChromaDB in Docker, then chose pgvector (2026-12-08) to avoid an extra service.

## Decision Drivers

1. **No new service on the VM**: memory and CPU headroom are small; one more container means more RAM, another port, another backup, another thing to restart.
2. **Consistency with `video_sources`**: a hidden or deleted video must disappear from chat results at once; the simplest way is the same database (joins, foreign keys, after-commit hooks).
3. **Backups and restores already cover PostgreSQL**; a second store would need its own.
4. **Good enough at the planned scale**: ≤ 50 ms nearest-neighbour search at 10,000 vectors.
5. **Reversible**: embeddings can be recomputed from title + description at any time (cents of API cost), so the store is a cache, not a source of truth.

## Considered Options

### Option 1: ChromaDB in Docker

A ChromaDB container next to Postgres, the app calls its HTTP API to upsert/query vectors keyed by video id.

| Pros | Cons |
|------|------|
| Purpose-built vector store, simple API | New service on a 2 GB VM (≈ 200–500 MB RAM resident) |
| Metadata filtering built in | Second source of state: must be kept in sync with `video_sources` across a network boundary (no transactions, no FK) |
| | Separate backup/restore and upgrade path; another port to firewall |
| | No Java client in the Spring golden path; HTTP integration to maintain |

### Option 2: pgvector in the existing PostgreSQL, side table `video_embeddings`

`CREATE EXTENSION vector`; a table `video_embeddings(video_id PK/FK → video_sources ON DELETE CASCADE, model, dimensions, text_hash, embedding vector(1536), updated_at)` with an HNSW index (`vector_cosine_ops`). Query joins `video_sources` to filter PUBLISHED and not HIDDEN.

| Pros | Cons |
|------|------|
| No new service; covered by the existing backups | Postgres image must change to one that ships pgvector (same major 17) — a one-time prod DB restart |
| Delete cascades; filters on status/visibility in the same SQL | HNSW build/memory grows with the catalog (small at ≤ 10k rows) |
| Model, dimensions and `text_hash` per row → re-embed only what changed, switch models later | Vector search shares the one vCPU with the rest of Postgres |
| `video_sources` (hot, read on every feed request) stays narrow | One extra join per chat query |

### Option 3: pgvector, `embedding` column on `video_sources`

Same extension, but a `vector(1536)` column (plus hash) directly on `video_sources`.

| Pros | Cons |
|------|------|
| No join | Widens the hottest table (≈ 6 KB per row) read by every feed/list query and cached in `FeedCache` |
| | Mixes a derived cache with source data; model changes need a schema change on the hot table |
| | Entity `VideoSource` gains a field the JPA layer must never load in normal reads |

### Option 4: No vectors in v1 (catalog in the prompt)

Send all PUBLISHED titles/descriptions to the chat model and let it pick.

| Pros | Cons |
|------|------|
| Zero infrastructure; fine for 70 videos | Prompt size and cost grow linearly with the catalog; breaks past a few hundred videos |
| | Every chat request pays for the whole catalog in input tokens |
| | Owner explicitly asked for embeddings + vector search |

---

## Decision Outcome

**Chosen Option:** Option 2 — pgvector in the existing PostgreSQL, side table `video_embeddings`

**Rationale:** It satisfies drivers 1–3 outright (no new service, same transaction/FK/backup as `video_sources`) and driver 4 comfortably (HNSW on ≤ 10k × 1,536-d vectors). The side table keeps the hot `video_sources` rows narrow and makes the embedding a rebuildable cache with its own model/version/hash (driver 5). The accepted trade-off is a one-time change of the Postgres container image and vector search sharing the single vCPU, which at chat volumes (a few requests per minute) is negligible next to feed traffic. ChromaDB is rejected for the extra RAM and the cross-store sync; the column variant for widening the hot table; catalog-in-prompt for cost that scales with the catalog.

### Quantified Impact *(estimates)*

| Metric | Before | After | Notes |
|--------|--------|-------|-------|
| Storage | 0 | ≈ 0.5 MB today; ≈ 60–80 MB at 10k videos (vectors + HNSW) | 1,536 × 4 bytes per vector |
| Nearest-neighbour query | n/a | < 5 ms today; ≤ 50 ms target at 10k | HNSW, `ef_search` default |
| RAM on the VM | — | + a few MB (shared buffers/index) | vs ≈ 200–500 MB for a ChromaDB container |
| Embedding cost | 0 | one call per changed video + one per chat message | small at this volume (verify current OpenAI pricing) |
| New services / ports | — | 0 | |

---

## Consequences

**Positive:**
- Chat retrieval is one SQL query that already filters out hidden/unpublished videos.
- Deleting a video removes its embedding (FK cascade); edits re-embed after commit via the existing invalidation hooks.
- Backups, restores and monitoring of the database cover the vectors with no extra work.
- Changing the embedding model later is a column value plus a backfill, not a migration of a separate store.

**Negative:**
- The production Postgres container must move from `postgres:17` to a pgvector-enabled image of the same major version (or have the extension installed), with a backup and a short DB restart.
- Local/dev environments and any restore target need the same pgvector-enabled image.
- `tech-strategy.md` gains a new data capability (pgvector) that future features may reuse — it must be documented there on acceptance.

**Risks:**
- *Image change breaks the DB on prod* → full backup and test restore first, same major version (17), keep the old image tag for rollback, do it in a quiet window.
- *Embeddings drift from source text* (missed hook) → `text_hash` on each row plus a nightly job that re-embeds rows whose hash differs or whose model changed.
- *Vector search CPU on the single vCPU* → chat is rate-limited per user and globally; HNSW keeps queries in milliseconds.

### Amendment 2026-12-10: thumbnail summaries join the embedded text

Half of the catalog has no description, so many vectors carried only a short title (AC-F3). Each video now also gets a
short AI-written description of its thumbnail, stored in a second side table `video_ai_summaries` (video_id, summary,
model, thumbnail_ref). The embedded and hashed text becomes `title + "\n" + description + "\n" + summary`, and the
summary is shown to the chat model as a `thumbnail:` line of each candidate.

- **Data routing:** thumbnails (public images of public videos) are sent to OpenAI (`gpt-4o-mini`, `detail: low`) as
  base64 data URLs, with the title. No user data is sent. The server downloads a thumbnail only over https from the host
  of `app.image-url`, without redirects, image types only, at most 2 MB (SSRF guard).
- **Freshness:** a summary is rewritten when it is missing, the vision model changed, or `thumbnail_path` changed;
  a changed summary changes the text hash, so the embedding is rebuilt by the same sweep.
- **Cost:** about 3,000 input tokens per image at `detail: low`, written once per thumbnail; counted on the system row of
  `ai_chat_usage`. Kill switch: `AI_CHAT_SUMMARY_ENABLED=false`.
- **Prompt injection:** the vision prompt treats text in the image and the title as data; summaries are capped at 600
  characters and only ever reach the model inside the delimited candidate block.

---

## Validation

- [x] Test restore of the latest backup into a pgvector-enabled `postgres:17` image succeeds, app boots against it
- [x] `CREATE EXTENSION vector` + table + HNSW index applied by Liquibase on a copy, then on prod
- [ ] Query plan uses the HNSW index; p95 ≤ 50 ms with 10,000 synthetic vectors
- [x] Hidden/deleted video never returned by the retrieval query (test)
- [x] Tech Strategy alignment confirmed and `tech-strategy.md` updated (Data → "Vector search: pgvector, ADR-0044")
- [x] Related plan document created: `docs/plans/plan-ai-video-chat.md`

---

## Links

- [PRD: AI Video Chat](../prd/PRD-ai-video-chat.md)
- [Spec: AI Video Chat](../specs/spec-ai-video-chat.md)
- [Sequence diagrams](../sequence/sequence-ai-video-chat.md)
- [ADR-0003: in-memory Guava cache](0003-use-cache.md) (why no Redis/extra services yet)
- [Load test report](../reports/load-test-2026-12-03-v48.md) (VM resource limits)

---

## Changelog

| Date | Author | Change |
|------|--------|--------|
| 2026-12-08 | nguyenhuuca + Claude Code | Initial draft: pgvector side table chosen over ChromaDB, a column on `video_sources`, and catalog-in-prompt |
| 2026-12-09 | nguyenhuuca + Claude Code | Accepted: prod on `pgvector/pgvector:pg17-bookworm` (bookworm keeps glibc 2.36), migrations applied, 70/70 videos embedded; HNSW p95 check at 10k rows still open |
| 2026-12-10 | nguyenhuuca + Claude Code | Amendment: AI thumbnail summaries (`video_ai_summaries`) join the embedded text; thumbnails go to OpenAI vision (AC-F3) |
