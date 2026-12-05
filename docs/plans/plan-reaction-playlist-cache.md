# Plan: Short-TTL cache for reaction summary and HLS playlist

| Field | Value |
|-------|-------|
| Status | ✅ Done (2026-12-05): deployed, load test Run 4 — peak ≈ 414 req/s, 0 HTTP 500 |
| Date | 2026-12-05 |
| Size | Small feature (~1 day): plan only, no PRD |
| Related | [load test report](../reports/load-test-2026-12-03-v48.md) · [ADR-0003](../adr/0003-use-cache.md) (Guava in-memory cache) · [ADR-0031](../adr/0031-hls-streaming.md) · [ADR-0042](../adr/0042-nginx-serves-hls-segments.md) |

## Problem

Load test of 2026-12-05 (1 vCPU / 2 GB, API-only ramp): nginx peaked at **≈ 270–300 req/s**. At that rate 269 requests failed with HTTP 500, all on two endpoints:

```
HikariPool-1 - Connection is not available, request timed out after 5249ms (total=10, active=8, idle=2, waiting=14)
```

Both endpoints hit the DB on **every** request although their answer rarely changes:

| Endpoint | DB work per request (today) |
|----------|-----------------------------|
| `GET /videos/{videoId}/reaction` (`VideoReactionServiceImpl.getSummary`, `@Transactional(readOnly)`) | `existsByIdAndVisibilityNotAndStatus` (404 gate) + `countByReaction` (GROUP BY); signed-in users also `findReaction`. 2 queries for a guest, 3 signed in, one connection held for the whole method |
| `GET /video-stream/hls/{fileId}/playlist.m3u8` (`HlsPlaybackServiceImpl.findPlaylist`) | `findBySourceId` then `isServable` (`hlsStatus READY && status PUBLISHED && visibility != HIDDEN`) + `Files.isRegularFile`. Same answer for every user |

Segments (nginx, ADR-0042) and Range streams (disk + chunk cache) do no DB lookup.

## Decisions

- **In-memory Guava cache, same pattern as `cache/FeedCache`** (`@Component`, own Guava cache, `invalidate…()` via `AfterCommit`). No new technology → **no ADR**. One JVM (HPA 1–1), so in-process invalidation is enough; the short TTL bounds staleness during a rolling deploy.
- **Playlist:** cache `fileId → Optional<Path>` for **10 min** (`app.cache.playlist-ttl`, default `10m`), max 2 000 entries. Every write that changes servability invalidates it (below), so the TTL is only a safety net for a missed path. Negative results (not servable / file missing) are cached too, so a burst of 404s does not hit the DB. Response headers unchanged (`Cache-Control: no-cache` stays — browser/CDN behaviour is out of scope).
- **Reaction:** cache only the **shared** part, `videoId → {exists, likeCount, dislikeCount}`, for **60 s** (`app.cache.reaction-ttl`, default `60s`), max 5 000 entries. `myReaction` stays a per-user query for signed-in users (guests — most of the traffic — need no DB at all). The cache lookup happens **outside** the read-only transaction, so a cache hit takes no Hikari connection.
- **Invalidation (after commit):**
  - Reaction: `react` / `removeReaction` evict that `videoId`, so the user sees their own vote at once; other viewers of the same video see a new vote within 60 s at most.
  - Both caches `invalidateAll()` wherever a video's servability or existence changes: `AdminVideoServiceImpl.updateStatus`, `updateVisibility`, `deleteVideo`, `disableHls`; `HlsTranscodeWorker` (`markHlsReady`, `markHlsOutputMissing`); `DriveVideoDownloaderImpl` reset/requeue of HLS. Reaction cache also on `AdminAccountServiceImpl` user delete (reactions cascade).
  - Bulk admin actions go through the same methods (`AdminVideoBulkServiceImpl`), so they are covered.
- **Not now:** raising `DB_POOL_SIZE` (Postgres shares the 1 vCPU; measure after this change first), HTTP caching at Cloudflare/nginx.

## Tasks

Each task merges to `main` on its own. RC-2 is blocked by RC-1 only because both add invalidation calls next to the same `feedCache.invalidate()` lines (merge order, not a branch stack).

| ID | Task | Acceptance criteria | Blocked by |
|----|------|--------------------|-----------|
| RC-1 | **Playlist cache**: `cache/PlaylistCache` (TTL `app.cache.playlist-ttl` default 10 min, 2 000, `get(fileId, loader)`, `invalidateAll()` after commit); `HlsPlaybackServiceImpl.findPlaylist` loads through it (DB query + file check inside the loader); invalidation calls at the write paths listed above | Tests: second call within TTL does no DB query (`verify(repo, times(1))`); negative result cached; each listed write path calls `invalidateAll` (unit tests on the services); after `disableHls` the next call reloads and returns empty; `VideoStreamControllerTest` playlist tests unchanged and green; `BeanConstructorTest` green; `mvn verify` ≥ 90 % | — |
| RC-2 | **Reaction counts cache**: `cache/ReactionSummaryCache` (TTL `app.cache.reaction-ttl` default 60 s, 5 000) storing `{exists, like, dislike}`; `getSummary` checks the cache first without a transaction, loads both queries in one read-only transaction on miss, 404 when `exists=false`; `findReaction` only for a signed-in user; `react`/`removeReaction` evict the video after commit; `invalidateAll` on video status/visibility/delete and user delete | Tests: guest hit → 0 repository calls; signed-in hit → only `findReaction`; react then summary shows the new count (eviction); 404 cached as `exists=false` and cleared by `updateStatus`; no transaction opened on a guest hit (service split or `TransactionTemplate`, asserted by test); existing `VideoReactionServiceImplTest` / `VideoReactionControllerTest` green; `mvn verify` ≥ 90 % | RC-1 |
| RC-4 | **Library cache** (added 2026-12-05, owner): `cache/CollectionCache` (TTL `app.cache.collections-ttl` default 10 min) holds the public collection list (was an in-class 30 s cache) and the video pages of PUBLIC collections (key id:page:size:hlsFlag; private collections never cached); `getPublic`/`getVideos` check it before opening a read-only transaction; collection writes evict it as before, and every catalog change evicts it through a new `FeedCache.onInvalidate` listener (status, visibility, delete, title, priority, HLS) | Guest cache hit → no transaction; admin bypasses the list cache; private pages not cached; `feedCache.invalidate()` and `addVideo` clear it (tests); `mvn verify` ≥ 90 % | — |
| RC-3 | **Verify & measure**: push (owner approval), prod smoke (`/v/48` plays, like/unlike updates count, admin hide → playlist 404 within one request); rerun the API-only ramp (`--stages 100:30,200:30,300:30,500:30,800:30`, ideally from a SGP droplet; temporary fail2ban whitelist removed afterwards) with `pidstat`/`vmstat`; append "Run 4" to the load test report; `docs/tracking.md`, `TASKS.md` | No `HikariPool … Connection is not available` in the app log at ≤ 300 req/s; peak req/s at nginx higher than ≈ 300; report updated | RC-2 |
