# Plan: Cold start and warm-up

| Field | Value |
|-------|-------|
| Status | 📋 Ready (planned 2026-12-06) |
| Date | 2026-12-06 |
| Size | Small feature (~1–2 days): plan only; an ADR only if the AOT cache spike (WU-5) is adopted |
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
- **D5 — AOT cache is a measured spike, not a decision yet.** Adopting it changes the deploy (extract layout, a training run per deploy, more disk/RAM during deploy) → if the spike shows a real gain, write ADR-0045 and a follow-up plan.
- **Not in scope:** zero-downtime blue/green deploy (two ports + nginx upstream switch), load shedding / admission control (bounded in-flight requests returning 503), CRaC (not in Temurin 25).

## Tasks

| ID | Task | Acceptance criteria | Blocked by |
|----|------|--------------------|-----------|
| WU-1 | **Warm-up lifecycle** (`config/WarmUpLifecycle` or similar): `SmartLifecycle` with phase < web server start (assert in a test against the Boot constant), runs D2 within `app.warmup.max-duration`, config `app.warmup.enabled` / `max-duration` / `rounds`, never throws | Unit tests: calls each target (both flag values, top-N ids from the feed); a failing target is logged and the rest still run; budget stops the loop; disabled → no calls; phase is below the web server's; `BeanConstructorTest` green; `mvn verify` ≥ 90 % | — |
| WU-2 | **Graceful stop** (server-only, owner go-ahead): back up `stopServer.sh`, SIGTERM + wait ≤ 35 s + `kill -9` fallback; record in memory | A deploy shows `Commencing graceful shutdown` and exits without `kill -9` when idle; downtime measured before/after | — |
| WU-3 | **Deploy + verify cold start**: push WU-1 (owner approval); measure `Started FunnyApp in …` and the warm-up line; then restart and start the Run 7 mix (200 req/s, `LOADTEST_BYPASS_IPS` set for the run only) **as soon as the port opens**; clean up test rows and the bypass afterwards | First-minute error rate after a restart drops from 65 % to < 5 %; no Hikari timeouts in the first minute; results appended to the load test report (Run 8) | WU-1 |
| WU-4 | **AOT cache spike** on the VM (no repo change): extract the jar to a test dir, one training run (`-XX:AOTCacheOutput`, `-Dspring.context.exit=onRefresh`) while the app is stopped or on a copy with a separate port, then measure startup with `-XX:AOTCache` with and without the OTel agent (`-Xlog:aot` to see what loads from the cache) | Table of startup times (baseline / AOT / AOT + agent), cache size, training time and RAM; recommendation written to the plan; if adopted → ADR-0045 + follow-up plan | WU-3 |
| WU-5 | **Docs**: tracking, TASKS, load test report link, memory (server-only `stopServer.sh`) | Docs updated in the same commits as the work | WU-3 |
