# Plan: Distributed Job Lock

## Overview

**Status:** Done
**Author:** nguyenhuuca
**Date:** 2026-12-28
**Tracking:** `docs/tracking.md` row "Distributed Job Lock"; tasks in `TASKS.md` → "Feature: distributed job lock"
**Related PRD:** [PRD-distributed-job-lock](../prd/PRD-distributed-job-lock.md)
**Related ADR:** [ADR-0050](../adr/0050-distributed-job-lock.md)
**Spec:** [spec-distributed-job-lock](../specs/spec-distributed-job-lock.md) · **Sequence:** [sequence-distributed-job-lock](../sequence/sequence-distributed-job-lock.md)

## Objective

Each cron fire of a `DynamicJobScheduler` job runs on exactly one pod, and "Run now" / `running` reflect the whole cluster. The mechanism is a lease row in a new Postgres table `job_lock` (spec Rules 1–9), with no new dependency.

## Scope

### In Scope

- Migration `202612280001-job-lock.sql`, `JobLock` entity, `JobLockRepository` (5 native statements from the spec).
- A `ClusterJobLock` port with a Postgres implementation, plus holder id, lease config and `@PreDestroy` release.
- Fire-slot capture for cron runs.
- Wiring into `DynamicJobScheduler.execute / runNow / isRunning`, and one lock query per `GET /admin/jobs`.
- A concurrency test with two schedulers over an in-memory lock that follows the SQL rules, plus a manual SQL check on local Postgres.
- Doc updates (ADR-0023 note, Javadoc, mkdocs nav, statuses).

### Out of Scope

- Syncing cron changes across pods, leader election, Redis/ShedLock, UI for the lock holder (PRD v2).
- `VideoImportWorker`, `HlsTranscodeWorker`, `ViewCountBuffer`, `InMemorySsePublisher`.
- Testcontainers / Postgres-backed CI tests (new dependency).
- Scaling prod to 2 replicas. This plan only makes it safe to do so.

## Technical Approach

### Architecture Changes

```
DynamicJobScheduler ──► ClusterJobLock (port, jobs/lock/)
        │                    └─ PostgresClusterJobLock ──► JobLockRepository ──► job_lock
        └─ SlotCronTrigger (wraps CronTrigger, remembers the planned fire instant)
ScheduledJobServiceImpl.list() ──► JobScheduler.runningNames()  (1 query for all jobs)
```

The flows are in [sequence-distributed-job-lock](../sequence/sequence-distributed-job-lock.md): §1 happy path, §2 fast job, §3 renewal/crash, §4 run now, §5 failures, §6 shutdown.

### Key Decisions

| Decision | Rationale |
|----------|-----------|
| A `ClusterJobLock` interface between the scheduler and the repository | `DynamicJobSchedulerTest` is Mockito-only, with no DB and no Testcontainers. A port lets the concurrency test share one `InMemoryClusterJobLock` between two schedulers |
| `JobLockRepository` methods are `@Modifying @Transactional` native queries returning `int` | Same as `HelpChunkRepository.upsert`, `VideoEmbeddingRepository.upsert` (ON CONFLICT, `@Transactional`). Each call is one statement in its own short transaction, and no transaction spans the job body |
| `SlotCronTrigger implements Trigger` delegates to `CronTrigger` and stores the last `nextExecution` result (truncated to seconds) in an `AtomicReference<Instant>` | Spec FR-3. **Must be proven in JL-2** with the real auto-configured scheduler (virtual threads → `SimpleAsyncTaskScheduler`) that the value read inside the task is the current fire, not the next one. **Fallback** if not: `fireAt = cron.next(start - 30s)` when that value ≤ start (valid because every job's period is ≥ 1 min) |
| Config in `AppProperties.Jobs.Lock` (`lease = PT5M`, `renewInterval = PT100S`), validated in the `PostgresClusterJobLock` constructor | Follows `AppProperties.VideoImport.downloadTimeout` / `Backup.timeout` (`Duration` with default). Invalid values fail startup (FR-8) |
| `JobScheduler.runningNames(): Set<String>` is added; `toDto` uses the set | `list()` must not query once per job (spec FR-5) |
| Renewal uses the existing `TaskScheduler.scheduleAtFixedRate(Runnable, Instant, Duration)` | No new executor; virtual threads are already on |
| One constructor per new `@Component` | `BeanConstructorTest` guard; memory "Verify app boots" |

## Implementation Steps

Each task merges to `main` on its own. A dependent task starts from `main` after its prerequisite has landed.

| ID | Task | Done when | Depends | Size |
|----|------|-----------|---------|------|
| **JL-1** | **Lock store.** Migration `api/src/main/resources/db/changelog/sql/202612280001-job-lock.sql` (spec DDL + rollback); `entity/JobLock`; `repo/JobLockRepository` with `acquire`, `renew`, `release`, `releaseAll`, `findLocked` (exact SQL from spec); `jobs/lock/ClusterJobLock` interface (`tryAcquire(name, fireAt)`, `renew(name)`, `release(name)`, `releaseAll()`, `lockedNames()`, `holderId()`, `renewInterval()`); `PostgresClusterJobLock` (`@Component`, one ctor, holder id `<HOSTNAME>-<8 hex SecureRandom>`, `@PreDestroy releaseAll` swallowing errors); `AppProperties.Jobs.Lock` with validation | Unit tests: holder id format and fallback, config validation (lease < 30 s, renew ≥ lease → `IllegalStateException`), `releaseAll` swallows `DataAccessException`, lease seconds passed to the repo. App boots locally and creates `job_lock`. Nothing uses it yet | — | M |
| **JL-2** | **Fire slot.** `jobs/SlotCronTrigger` (delegating `Trigger`, `plannedFire()` getter). Test with a real `SimpleAsyncTaskScheduler` (virtual threads) and a `*/1 * * * * *` cron: the value read inside the task equals the second boundary of that fire, for 3 consecutive fires. If the test shows the next fire instead, implement the fallback from Key Decisions and test it | Tests green; the chosen variant is noted in the Progress Log | — | S |
| **JL-3** | **Wire the scheduler.** `DynamicJobScheduler`: ctor gets `ClusterJobLock`. `reschedule` uses `SlotCronTrigger` and passes `fireAt`. `execute(name, task, trigger, fireAt)` follows spec FR-2 order (local CAS → SKIPPED as today; acquire 0 → WARN, no record; acquire throws → ERROR, no record; INFO on start; renewal via `scheduleAtFixedRate`; `finally` cancel renewal + release (WARN on error) + clear flag). Renewal returning 0 → ERROR + cancel. `isRunning` = local flag or in `lockedNames()`. `runNow` refuses when `isRunning`. New `runningNames()`. `ScheduledJobServiceImpl.list()/toDto` uses it. Update the class Javadoc ("One replica only" → cluster-wide lock, ADR-0050) | `DynamicJobSchedulerTest` and `ScheduledJobServiceImplTest` updated (mock `ClusterJobLock`); new cases: acquire 0 → no `runService.record`, WARN logged; acquire throws → body not run; release throws → SUCCESS still recorded; renew 0 → ERROR + cancel; `runNow` false when locked elsewhere; `list()` calls `runningNames()` once | JL-1, JL-2 | M |
| **JL-4** | **Concurrency test.** Test-only `InMemoryClusterJobLock` that applies the spec SQL rules atomically (`ConcurrentHashMap.compute`, injectable `Clock`). `DynamicJobSchedulerClusterTest`: two `DynamicJobScheduler` instances share it, with the tasks captured from mocked `TaskScheduler`s and run from two threads at once. Cover EC-1/15, EC-2, EC-3, EC-4, EC-6, EC-8, EC-9, EC-10 | Each EC asserts the exact number of body executions and `job_run` records. The test fails if `tryAcquire` is stubbed to always return true (seeded-bug check) | JL-3 | M |
| **JL-5** | **SQL check on local Postgres.** Run the 5 statements from the spec in two `psql` sessions against the local DB (pgvector pg17) for EC-1 (concurrent upsert on a missing row and on an expired row), EC-2 (same `fireAt` after release), EC-6, renew/release by a non-owner. Record the results in the Progress Log | All checks match the spec; any mismatch is fixed in the repository SQL and the spec in the same commit | JL-1 | S |
| **JL-6** | **Docs.** ADR-0050 → Accepted; ADR-0023 gets a note "D3 overlap guard amended by ADR-0050"; PRD → Approved; spec → Approved; sequence status → As-built; `mkdocs.yml` nav (ADR after line 104 group, PRD, Specs, Sequence Diagrams, Plans); `docs/tracking.md` row → ✅ | mkdocs nav paths exist; tracking row updated | JL-3, JL-4, JL-5 | S |
| **JL-7** | **Ship + prod check.** Quality gates, commit, **ask before push**, watch CI ("Funny App Build and Deploy"). Prod (1 replica): app boots; `job_lock` exists; after the next `log-stats` fire, `SELECT * FROM job_lock` shows a row with this pod's holder id and `last_fire_at` on a 5-minute boundary; Admin → Jobs "Run now" works and shows `running` | CI green, the prod checks above pass, `session.txt` done | JL-6 | S |

Dependency graph:

```
JL-1 ─┬─► JL-3 ─► JL-4 ─┐
JL-2 ─┘                 ├─► JL-6 ─► JL-7
JL-1 ─────► JL-5 ───────┘
```

JL-1 and JL-2 can run in parallel; JL-5 can run in parallel with JL-3/JL-4.

## Files to Modify

| File | Action | Description |
|------|--------|-------------|
| `api/src/main/resources/db/changelog/sql/202612280001-job-lock.sql` | Create | `job_lock` table (picked up by `includeAll`) |
| `api/src/main/java/com/canhlabs/funnyapp/entity/JobLock.java` | Create | JPA entity for the repository (excluded from coverage like other entities) |
| `api/src/main/java/com/canhlabs/funnyapp/repo/JobLockRepository.java` | Create | 5 native statements |
| `api/src/main/java/com/canhlabs/funnyapp/jobs/lock/ClusterJobLock.java` | Create | Port |
| `api/src/main/java/com/canhlabs/funnyapp/jobs/lock/PostgresClusterJobLock.java` | Create | Implementation, holder id, `@PreDestroy` |
| `api/src/main/java/com/canhlabs/funnyapp/jobs/SlotCronTrigger.java` | Create | Fire-slot capture |
| `api/src/main/java/com/canhlabs/funnyapp/config/AppProperties.java` | Modify | `Jobs.Lock` (`lease`, `renewInterval`) |
| `api/src/main/java/com/canhlabs/funnyapp/jobs/DynamicJobScheduler.java` | Modify | Lock wiring, Javadoc |
| `api/src/main/java/com/canhlabs/funnyapp/service/JobScheduler.java` | Modify | `runningNames()` |
| `api/src/main/java/com/canhlabs/funnyapp/service/impl/ScheduledJobServiceImpl.java` | Modify | `list()` uses `runningNames()` once |
| `api/src/test/java/com/canhlabs/funnyapp/jobs/DynamicJobSchedulerTest.java` | Modify | New ctor arg + lock cases |
| `api/src/test/java/com/canhlabs/funnyapp/jobs/DynamicJobSchedulerClusterTest.java` | Create | Two-scheduler concurrency test |
| `api/src/test/java/com/canhlabs/funnyapp/jobs/lock/InMemoryClusterJobLock.java` | Create | Test fake following the SQL rules |
| `api/src/test/java/com/canhlabs/funnyapp/jobs/lock/PostgresClusterJobLockTest.java` | Create | Holder id, config, error handling |
| `api/src/test/java/com/canhlabs/funnyapp/jobs/SlotCronTriggerTest.java` | Create | Real scheduler slot test |
| `api/src/test/java/com/canhlabs/funnyapp/service/impl/ScheduledJobServiceImplTest.java` | Modify | `runningNames()` stub |
| `docs/adr/0023-dynamic-cron-jobs.md`, `docs/adr/0050-…`, PRD, spec, sequence, `mkdocs.yml`, `docs/tracking.md` | Modify | JL-6 |

## Dependencies

### Code Dependencies

- `DynamicJobScheduler`, `JobRegistry`, `JobRunService` (ADR-0023, job-run history), all in place.
- `AppProperties` (`@ConfigurationProperties("app")`).
- Spring `TaskScheduler` (auto-configured, virtual threads), `CronTrigger`, `Trigger`.

### Service Dependencies

- PostgreSQL (prod `my-postgres`, pgvector pg17) via Liquibase. Nothing else.

## Testing Strategy

### Unit Tests

| Component | Test Cases | Status |
|-----------|------------|--------|
| `PostgresClusterJobLock` | Holder id format/fallback; config validation; lease seconds passed; `releaseAll` error swallowed | Pending |
| `SlotCronTrigger` | Planned instant equals the current cron boundary with the real scheduler (3 fires); seconds truncated | Pending |
| `DynamicJobScheduler` | Acquire 1/0/throws; release throws; renew 0/throws; local overlap → SKIPPED unchanged; `runNow`/`isRunning`/`runningNames` cluster-wide; manual run passes `fireAt = null` | Pending |
| `ScheduledJobServiceImpl` | `list()` calls `runningNames()` once; `running` mapped from the set | Pending |

### Integration Tests

| Scenario | Expected Outcome | Status |
|----------|------------------|--------|
| Two schedulers, same slot, concurrent (EC-1/15) | 1 body run, 1 record, 1 WARN | Pending |
| Fast job, late second scheduler (EC-2) | 1 body run | Pending |
| Holder crash, lease expiry, next slot (EC-3) | Next slot runs on the other scheduler | Pending |
| Long job with renewals (EC-4) | No second run while renewing | Pending |
| Same slot after expiry (EC-6) | Not re-run | Pending |
| Two concurrent manual runs (EC-8) | 1 MANUAL record | Pending |
| Cron during manual (EC-9), manual after cron (EC-10) | Cron slot skipped; manual runs | Pending |

### Manual Testing

- JL-5: the spec SQL in two `psql` sessions on local Postgres.
- JL-7: `./startLocal.sh` boots, `job_lock` gets a row after the first fire; prod check after deploy.

## Rollback Plan

1. Revert the JL-3 commit: the scheduler goes back to the local guard only. JL-1/JL-2 code is unused and harmless.
2. `job_lock` can stay; nothing else reads it. Dropping it is an optional later migration, never a manual DDL.
3. No data migration, no API contract change, no frontend change.

## Risks

| Risk | Mitigation |
|------|------------|
| `SlotCronTrigger` reads the next fire instead of the current one under `SimpleAsyncTaskScheduler` | JL-2 proves it with the real scheduler before JL-3; the fallback (`cron.next(start - 30s)`) is defined |
| The in-memory fake drifts from the real SQL | JL-5 checks the real SQL by hand; the fake's Javadoc cites the spec statements; any SQL change updates both in one commit |
| A new bean breaks startup (no `@SpringBootTest`) | One ctor per bean (`BeanConstructorTest`); local boot in JL-1 and JL-7 |
| Liquibase migration during a rolling deploy | Additive table only; `prepareThreshold=0` already set |
| WARN noise from lock losers once N ≥ 2 | Accepted (owner decision); one line per losing pod per fire |
| Coverage drops below 90% | Entity excluded; every new class has unit tests; JL-4 covers the scheduler paths |

## Checklist

### Before Starting

- [ ] PRD, ADR-0050, spec and sequence reviewed by the owner
- [ ] `session.txt` written for this task

### Before PR

- [ ] `mvn verify` green, coverage ≥ 90%
- [ ] `BeanConstructorTest` green
- [ ] App boots locally (`./startLocal.sh`), `job_lock` created
- [ ] JL-5 SQL check recorded

### Before Merge

- [ ] Owner approves the push (CI deploys from `main`)
- [ ] CI green; prod check (JL-7) done

## Notes

- Prod stays at 1 replica after this plan; the visible change is the INFO line per run and the `job_lock` table.
- The admin `running` flag can stay true for up to 5 min after a pod crash (spec EC-3); a graceful stop clears it right away (EC-14).

## Progress Log

| Date | Update |
|------|--------|
| 2026-12-28 | Plan drafted from spec + ADR-0050; 7 tasks JL-1..JL-7 |
| 2026-12-28 | JL-2: fallback variant. A real `SimpleAsyncTaskScheduler` computes the next fire while the job runs, so there is no `plannedFire()`; use `SlotCronTrigger.currentSlot(cron, zone, start)` (30 s look-back, 1 s early-timer tolerance) |
| 2026-12-28 | JL-5: spec SQL run on a throwaway `pgvector/pgvector:pg17-bookworm` (PostgreSQL 17.12) in two `psql` sessions. All match: EC-1 missing row and expired row, concurrent → the second session blocks until the first commits (~2.5 s), then 0 rows; EC-2 same slot after release → 0; next slot after release → taken; live lease + new slot → 0; EC-6 expired lease + same or older slot → 0; manual (`CAST(NULL AS timestamptz)`) while held → 0, after release → taken and `last_fire_at` kept; renew/release by a non-owner → 0 rows; renew by owner → 1; `releaseAll` frees only the holder's live rows; `findLocked` lists live leases only. Hibernate binding of a null `Instant` still to be seen in the app run (JL-7 local boot) |
| 2026-12-28 | JL-3 `895168f1`, JL-4 `91a5416e` merged; `mvn verify` green (2761 tests), LINE 96.53%. Local boot against an empty Postgres stopped before Spring started: the changelog cannot build a DB from scratch, because `users` and `video_sources` were created before Liquibase. This is not caused by this feature; the `job_lock` changeset itself was read and is plain DDL already run in JL-5. Hibernate null-`Instant` binding is therefore checked in prod (JL-7, first "Run now") |
| 2026-12-28 | Local boot check (owner-approved prod `pg_dump --schema-only` + `databasechangelog` rows loaded into a throwaway pgvector pg17 container): app boots, Liquibase runs only `202612280001-job-lock` (32 ms). Seeded `log-stats` (`0 * * * * *`) + a local SUPER_ADMIN. "Run now" (`fireAt = null`) → SUCCESS, so Hibernate binds the null `Instant` fine; lock held by a fake other holder → POST 409 `error.job.running` and `running=true`; cron `last_fire_at` on whole minutes. **Two app instances on one DB, 3 fires (10:48–10:50): each fire ran on exactly one instance (winner alternated), the other logged the WARN, 1 SUCCESS row per minute.** Note: the API expects the raw JWT in `Authorization` (no `Bearer ` prefix) |
| 2026-12-28 | JL-7: pushed `7c726f41`, CI green (build, tests, docker, deploy). Prod: health UP, changeset `202612280001-job-lock` EXECUTED. `log-stats` is disabled in prod, so the check used the 04:15 UTC fire: `expire-payment-orders`, `notification-digest`, `sync-drive-videos` each took the lock (`locked_by` `my-app-<hex>`, `last_fire_at` 04:15:00, released after the run), 1 SUCCESS row each, 0 ERROR lines since start |
