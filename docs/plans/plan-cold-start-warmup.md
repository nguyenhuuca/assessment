# Plan: Cold start and warm-up

| Field | Value |
|-------|-------|
| Status | ✅ Done (2026-12-06), target partly met: see Outcome |
| Date | 2026-12-06 |
| Size | Small feature (~1 day): plan only, no ADR |
| Related | [load test report, Run 7](../reports/load-test-2026-12-03-v48.md) · [ADR-0043](../adr/0043-jdk-25-lts.md) (JDK 25) · [plan-reaction-playlist-cache](plan-reaction-playlist-cache.md) |

## Problem

Load test Run 7 (2026-12-06): the same mix that runs clean when the app is warm (200 req/s incl. 50 writes/s → 0.1 % errors) failed with **65 % errors** when it started **77 s after a restart**. Cold JIT and empty caches made every request slow on the single vCPU; requests held the 20 Hikari connections longer, 250–280 requests queued for a connection, then 500s (pool timeout) and 502s (nginx: no live upstream). Postgres stayed at 0–3 % CPU.

Every deploy hits this window:

- `deploy-funny-app.sh` (server-only) runs `stopServer.sh` (`kill -9`) then `startServer.sh`: **≈ 80–90 s of 502s**, then the new JVM takes traffic as soon as Tomcat listens.
- Startup is ≈ 76 s (`Started FunnyApp in 76.64 seconds (process running for 95.8)`), spread over Spring context refresh, Hibernate, Liquibase and the OTel agent on 1 vCPU.

## Current state (explored 2026-12-06)

| Item | Today |
|------|-------|
| Startup hooks | `JwtProvider.warmUp()` (`@PostConstruct`, `filter/JwtProvider.java:49-56`) only. `@EventListener(ApplicationReadyEvent)` work after start: `DynamicJobScheduler:49`, `HlsTranscodeWorker:89`, `VideoImportWorker:88`, `VideoFileSizeBackfill:32`, `DriveVideoDownloaderImpl:135`. No `SmartLifecycle`. |
| Caches filled on first request | `FeedCache` (keyed by HLS flag), `CollectionCache`, `ReactionSummaryCache`, `PlaylistCache` |
| In-process warm-up targets (guest, no security context needed) | `StreamVideoServiceImpl.getVideosToStream()` (both flag values), `VideoCollectionServiceImpl.getPublic()`, `VideoReactionServiceImpl.getSummary(id)` and `HlsPlaybackService.findPlaylist(sourceId)` for the top feed items, `PaymentOrderServiceImpl.isOrderingEnabled()`. Write paths (`recordView`, `createOrder`) are **not** warmed. |
| Hikari | `maximum-pool-size ${DB_POOL_SIZE:10}` (prod 20), `connection-timeout 5000`, `minimum-idle` default = pool size |
| Web server | Tomcat on virtual threads; Spring graceful shutdown is on (logs show `GracefulShutdown`) but the deploy kills with `kill -9` |
| Readiness | nginx proxies straight to `localhost:8081`; no health gate. Helm probes exist but prod is the VM |
| JDK 25 AOT cache | Spring Boot 4 supports it on the extracted layout (`-Djarmode=tools extract`, train with `-XX:AOTCacheOutput=app.aot -Dspring.context.exit=onRefresh`, run with `-XX:AOTCache=app.aot`). Must be regenerated for every jar/JDK change; training starts the context (Liquibase → needs the DB); one-step training needs ≈ 2× heap; classes rewritten by the OTel agent are excluded, so the gain with the agent is unknown |

## Decisions

- **D1 — Warm up before Tomcat listens.** A `SmartLifecycle` bean with a phase **lower than the web server's start/stop lifecycle** runs the warm-up during context start, so the port opens only once the hot paths are compiled and the caches are full. Until then nginx returns 502 exactly as it does today while the JVM boots, so no new failure mode is added.
- **D2 — What the warm-up does** (in-process calls, no HTTP): `getVideosToStream()` for both HLS flag values; `getPublic()`; `getSummary` + `findPlaylist` for the top 10 feed videos; `isOrderingEnabled()`; then repeat the read calls and the JSON serialization of their DTOs (`JsonMapper`) for a fixed number of rounds so the JIT compiles them. Touches the Hikari pool, so connections are open before traffic.
- **D3 — Safe by construction.** `app.warmup.enabled` (default `true`) and `app.warmup.max-duration` (default `20s`): a time budget, every call wrapped so an error is logged at WARN and never fails or blocks startup beyond the budget. One INFO line at the end: duration, rounds, caches filled.
- **D4 — Stop gracefully.** Server-only `stopServer.sh`: SIGTERM, wait up to 35 s for the PID to exit (Spring graceful shutdown finishes in-flight requests), `kill -9` only as a fallback. Backup first.
- **Not in scope:** JDK 25 AOT cache (owner decision 2026-12-06: warm-up is enough), zero-downtime blue/green deploy (two ports + nginx upstream switch), load shedding / admission control (bounded in-flight requests returning 503), CRaC (not in Temurin 25).

## Outcome (2026-12-06, load test Run 8)

Warm-up alone did not help (64.5 % errors). A thread dump and per-10 s error buckets found the real chain, fixed in this order:

- **D5, view counts batched** (`ViewCountBuffer`, c8f45586): one `UPDATE view_count + 1` per view put every viewer of a video on one row lock; when the app is slow the lock holder waits for CPU and the waiters take the whole pool. Now views add to an in-memory counter, written once per video every `app.views.flush-interval-ms` (5 s) and on graceful shutdown; up to 5 s of views lost on `kill -9`.
- **D6, load shedding at nginx** (server-only): `limit_conn api_conc 200` on `/api/` (video Range streams and SSE not counted), `limit_conn_status 503`, upstream `127.0.0.1:8081` instead of `localhost` (two addresses, each marked down after one timeout → `no live upstreams`). App-level `ConcurrencyLimitFilter` (fa6f1360, bfb87a6a) stays as a safety net at 256: shedding inside the app was measured worse, a rejected request still costs CPU there.
- **Result:** first two minutes after a restart under 200 req/s: 28 % fast 503s (was 65 % timeouts/500/502), p50 0.3 s, 0 pool timeouts, errors falling to ≈ 6–8 % by 110 s. The < 5 % target is not met; the remaining cost is JIT CPU on 1 vCPU. Next levers if needed: JDK 25 AOT cache, a second vCPU, deploy off peak.

## Tasks

| ID | Task | Acceptance criteria | Blocked by |
|----|------|--------------------|-----------|
| WU-1 | **Warm-up lifecycle** (`config/WarmUpLifecycle` or similar): `SmartLifecycle` with phase < web server start (assert in a test against the Boot constant), runs D2 within `app.warmup.max-duration`, config `app.warmup.enabled` / `max-duration` / `rounds`, never throws | Unit tests: calls each target (both flag values, top-N ids from the feed); a failing target is logged and the rest still run; budget stops the loop; disabled → no calls; phase is below the web server's; `BeanConstructorTest` green; `mvn verify` ≥ 90 % | — |
| WU-2 | **Graceful stop** (server-only, owner go-ahead): back up `stopServer.sh`, SIGTERM + wait ≤ 35 s + `kill -9` fallback; record in memory | A deploy shows `Commencing graceful shutdown` and exits without `kill -9` when idle; downtime measured before/after | — |
| WU-3 | **Deploy + verify cold start**: push WU-1 (owner approval); measure `Started FunnyApp in …` and the warm-up line; then restart and start the Run 7 mix (200 req/s, `LOADTEST_BYPASS_IPS` set for the run only) **as soon as the port opens**; clean up test rows and the bypass afterwards | First-minute error rate after a restart drops from 65 % to < 5 %; no Hikari timeouts in the first minute; results appended to the load test report (Run 8) | WU-1 |
| WU-4 | **Docs**: tracking, TASKS, load test report link, memory (server-only `stopServer.sh`) | Docs updated in the same commits as the work | WU-3 |
