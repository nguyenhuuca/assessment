# Feature Specification: Distributed Job Lock

<!--
Feature Specification
Filename: docs/specs/spec-distributed-job-lock.md
Owner: nguyenhuuca
Handoff to: Builder (/builder), QA Engineer (/qa-engineer)
-->

## Metadata

**Status:** Implemented
**Author:** nguyenhuuca
**Date:** 2026-12-28
**Related PRD:** [PRD-distributed-job-lock](../prd/PRD-distributed-job-lock.md)
**Related ADR:** [ADR-0050 Distributed Job Lock](../adr/0050-distributed-job-lock.md)
**Sequence diagrams:** [sequence-distributed-job-lock](../sequence/sequence-distributed-job-lock.md)

---

## Overview

`DynamicJobScheduler` must take a cluster-wide lease lock in a new Postgres table `job_lock` before it runs any job in `JobRegistry`, whether the run comes from its cron or from "Run now". With N pods, each cron fire then runs on exactly one pod. The other pods log a WARN and record nothing. A lock left by a dead pod frees itself when its lease expires.

---

## Business Rules

### Rule 1: One run per cron fire

For one job and one planned fire time (`fireAt`, the cron boundary computed by the job's `CronTrigger`), at most one pod in the cluster runs the job body. This holds even when the first pod has already finished and released the lock before another pod tries.

### Rule 2: One run at a time per job

While a job holds a live lease (`locked_until > now()`), no other run of that job starts on any pod, whether cron or manual.

### Rule 3: Losers log, never record

A pod that does not get the lock must not run the job body and must not write a `job_run` row. It logs one WARN line with the job name, trigger and `fireAt`.

> Owner decision 2026-12-28 (spec Q4). It replaces PRD FR-2 and ADR-0050 D7 "loser records SKIPPED". Retention (`KEEP_PER_JOB = 100`) and "last run" on Admin → Jobs stay as they are.

### Rule 4: Same-pod overlap is unchanged

The in-memory `AtomicBoolean` guard is checked first, before any SQL. When it is already set on this pod, the run is recorded as `SKIPPED` in `job_run` exactly as today (ADR-0023 D3).

### Rule 5: Lease

- A taken lock gets `locked_until = now() + lease`, with lease = `app.jobs.lock.lease` (default `PT5M`).
- While the job body runs, the holder renews every `app.jobs.lock.renew-interval` (default `PT100S`).
- A lock whose `locked_until < now()` is free, whoever holds it.

### Rule 6: Owner-only changes

Renew and release change a row only when `locked_by` equals this pod's holder id. A pod that lost its lease cannot extend or clear someone else's lock.

### Rule 7: DB clock only

Every time comparison and every new `locked_until` value uses Postgres `now()`. The only time a pod sends is `fireAt`, a cron boundary that is the same on every pod.

### Rule 8: Fail closed

If the acquire statement throws (DB down, timeout), the job body does not run. The pod logs an ERROR and records nothing.

### Rule 9: Manual runs have no slot

A `runNow` run uses `fireAt = null`. It needs only a free lease, and it must not change `last_fire_at`.

---

## Functional Requirements

### FR-1: Lock table and repository

- Migration `202612280001-job-lock.sql` must create `job_lock` (see Database Changes).
- A new `JobLockRepository` (native queries, `@Modifying`) must expose:
  - `int acquire(String name, String holder, long leaseSeconds, Instant fireAt)`: 1 means taken, 0 means not taken.
  - `int renew(String name, String holder, long leaseSeconds)`: 1 means renewed, 0 means the lease is lost.
  - `int release(String name, String holder)`.
  - `int releaseAll(String holder)`.
  - `List<String> findLocked()`: names with `locked_until > now()`.
- Each method must be a single SQL statement. No method holds a transaction or connection beyond that statement.

### FR-2: Acquire before running

`DynamicJobScheduler.execute(name, task, trigger, fireAt)` must, in this order:
1. Run the local `AtomicBoolean` check. If it fails, record `SKIPPED` and return (Rule 4).
2. Call `acquire`.
   - If it returns 0, clear the local flag, log a WARN (Rule 3) and return.
   - If it throws, clear the local flag, log an ERROR (Rule 8) and return.
3. Log INFO `Job '{name}' started on {holder} trigger={trigger} fireAt={fireAt}`.
4. Start the renewal task (FR-4), run the body, and record SUCCESS or FAILED as today.
5. In `finally`: cancel renewal, call `release`, clear the local flag. A `release` error is logged as WARN and swallowed. The lease then expires by itself.

### FR-3: Fire slot capture

- Every cron run must pass the planned instant of its own fire to `execute` as `fireAt`, in whole seconds, and every pod must compute the same value for the same fire.
- Manual runs pass `null`.
- As built (JL-2): `fireAt = SlotCronTrigger.currentSlot(cron, zone, start)` with `start` taken when the run begins. It returns `cron.next(start - 30s)` when that value is ≤ `start + 1s`, else `start` in whole seconds. The 1 s tolerance covers a timer that fires a few ms before the boundary.
- Why not the trigger's own value: with virtual threads Boot uses `SimpleAsyncTaskScheduler`, which computes the next fire while the job is still running, so a remembered `nextExecution` value read inside the job is usually already the following fire (measured in JL-2).
- Limits: needs a cron period above 31 s (the admin API allows at most one run per minute). A run that starts more than 30 s late gets its own start second, which other pods do not share.

### FR-4: Lease renewal

- After a successful acquire, schedule `renew` at fixed rate `renew-interval` on the existing `TaskScheduler`.
- If `renew` returns 0, log ERROR `Job '{name}' lost its lock on {holder}; another instance may run it`, then cancel the renewal. The job body keeps running, because it cannot be interrupted safely.
- If `renew` throws, log WARN and keep trying at the next interval.

### FR-5: Cluster-wide `isRunning` and `runNow`

- `isRunning(name)` must return true when the local flag is set **or** `name` is in `findLocked()`.
- `ScheduledJobServiceImpl.list()` must call `findLocked()` once per request, not once per job.
- `runNow(name)` must return false (HTTP 409 `error.job.running`) when `isRunning(name)` is true. Otherwise it schedules `execute(..., MANUAL, null)` as today. If two pods accept clicks at the same moment, Rule 2 lets only one of them run; the other logs a WARN.

### FR-6: Holder id

- At bean creation, holder id = `<host>-<8 lowercase hex>`, max 128 chars.
- `<host>` is the `HOSTNAME` env var, falling back to `InetAddress.getLocalHost().getHostName()`, falling back to `unknown`.
- The hex part comes from `SecureRandom`.
- It is constant for the JVM's life.

### FR-7: Release on shutdown

On `@PreDestroy` the scheduler must call `releaseAll(holder)`, so a graceful restart does not block jobs for the full lease. Errors are logged and swallowed.

### FR-8: Configuration

- `app.jobs.lock.lease` (`Duration`, default `PT5M`) and `app.jobs.lock.renew-interval` (`Duration`, default `PT100S`).
- Startup must fail with a clear message when `renew-interval >= lease` or `lease < PT30S`.

---

## API Changes

### New Endpoints

None.

### Modified Endpoints

#### GET `/v1/funny-app/admin/jobs` and POST `/v1/funny-app/admin/jobs/{name}/runs`

**Change:** semantics only, no contract change.
- `ScheduledJobDto.running` is now true when the job runs on **any** pod.
- POST returns 409 when the job runs on any pod.

**Before:** `running` and 409 reflected only the pod that served the request.

**After:** same JSON shape and the existing error:

| HTTP Status | Code | Message | Condition |
|-------------|------|---------|-----------|
| 409 | `409` / `error.job.running` | "The job is already running" / "Job đang chạy" | The local flag is set, or `job_lock.locked_until > now()` for this job |

Auth, roles, `@AuditLog("runScheduledJob")` and `@RateLimited(permit = 5)` stay unchanged.

---

## Database Changes

### New Tables

```sql
--liquibase formatted sql
--changeset funnyapp:202612280001-job-lock
CREATE TABLE job_lock (
    name          VARCHAR(64)  PRIMARY KEY,      -- = scheduled_job.name / JobRegistry key
    locked_by     VARCHAR(128) NOT NULL,         -- holder id <host>-<hex>
    locked_until  TIMESTAMPTZ  NOT NULL,         -- lease end, DB clock
    last_fire_at  TIMESTAMPTZ,                   -- last cron slot taken; NULL = only manual runs so far
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
--rollback DROP TABLE job_lock;
```

> Migration file: `api/src/main/resources/db/changelog/sql/202612280001-job-lock.sql` (picked up by `includeAll`).
> No extra index: all lookups use the primary key, and `findLocked` scans 12 rows.
> **Assumption:** no FK to `scheduled_job`. A stale row for a deleted job is harmless and keeps the migration additive.

### Statements (exact semantics)

```sql
-- acquire: 1 row = taken
INSERT INTO job_lock (name, locked_by, locked_until, last_fire_at, updated_at)
VALUES (:name, :holder, now() + make_interval(secs => :leaseSeconds), :fireAt, now())
ON CONFLICT (name) DO UPDATE
   SET locked_by    = EXCLUDED.locked_by,
       locked_until = EXCLUDED.locked_until,
       last_fire_at = COALESCE(EXCLUDED.last_fire_at, job_lock.last_fire_at),
       updated_at   = now()
 WHERE job_lock.locked_until < now()
   AND (EXCLUDED.last_fire_at IS NULL
        OR job_lock.last_fire_at IS NULL
        OR job_lock.last_fire_at < EXCLUDED.last_fire_at);

-- renew: 1 row = still owner
UPDATE job_lock SET locked_until = now() + make_interval(secs => :leaseSeconds), updated_at = now()
 WHERE name = :name AND locked_by = :holder AND locked_until >= now();

-- release
UPDATE job_lock SET locked_until = now(), updated_at = now() WHERE name = :name AND locked_by = :holder;

-- releaseAll (shutdown)
UPDATE job_lock SET locked_until = now(), updated_at = now() WHERE locked_by = :holder AND locked_until > now();

-- findLocked
SELECT name FROM job_lock WHERE locked_until > now();
```

### Modified Tables

| Table | Change | Column | Type | Notes |
|-------|--------|--------|------|-------|
| `job_run` | None | — | — | Loser pods write nothing (Rule 3) |
| `scheduled_job` | None | — | — | Lock state is kept apart (ADR-0050 D1) |

---

## Security Requirements

### Authentication

No new endpoint. The existing `/v1/funny-app/admin/jobs/**` rules apply (JWT, role-guarded in `WebSecurityConfig`).

### Authorization

Unchanged. ADMIN reads. SUPER_ADMIN with the ADMIN permission can run a job now or edit it.

### Data Validation

| Field | Rule | Error |
|-------|------|-------|
| `app.jobs.lock.lease` | ≥ `PT30S` | Startup fails (FR-8) |
| `app.jobs.lock.renew-interval` | > 0 and < `lease` | Startup fails (FR-8) |
| `name` (repository) | Always a `JobRegistry` key, never user input | — |

All SQL uses bound parameters (CWE-89).

### Sensitive Data

The holder id contains the hostname only (no IP, no secret). Log lines contain the job name, trigger, `fireAt` and holder id. No user data.

---

## Caching Impact

No cache impact. The Guava caches are untouched, and lock state is never cached: every check reads the DB.

---

## Frontend Changes

### New Routes

None.

### Modified Components

None. `AdminJobsTab.jsx` already shows `job.running` and disables "Run now" while it is true. The value is now cluster-wide.

### State Management

No new query keys. The existing admin jobs query is used unchanged.

---

## Event / Job Changes

### Domain Events

| Event | Change | Schema |
|-------|--------|--------|
| `JobFailedEvent` | No change | Still published only by the pod that ran the job and recorded FAILED |

### Scheduled Jobs

- All 12 `JobRegistry` jobs go through the lock. No job body in `AppScheduler` changes.
- The lock does not cover the `@Scheduled` methods in `VideoImportWorker`, `HlsTranscodeWorker` (per-row claims), `ViewCountBuffer` and `InMemorySsePublisher`, which are per pod by design.

---

## Non-Functional Requirements

### Performance

| Operation | Target | Notes |
|-----------|--------|-------|
| `acquire` / `renew` / `release` | < 20 ms p99 locally, < 50 ms p95 in prod | Single PK upsert/update |
| `findLocked` | < 10 ms | ≤ 12 rows |
| `GET /admin/jobs` | Within 5 ms of today | One extra query per request |
| Connections held during the job body | 0 | Each call borrows a connection for one statement |

### Availability

- With the DB down, jobs do not run (fail closed). They could not do useful work without the DB anyway.
- A pod crash blocks its job for at most `lease` (5 min). A graceful stop releases the lock right away (FR-7).
- Rollback: revert the code. The `job_lock` table can stay, since nothing else reads it.

### Scalability

- Lock traffic is O(fires × pods). With 2 pods that is about 900 statements/day in total, which is negligible.
- The design works for any N, because every pod uses the same PK row per job.

---

## Edge Cases

### EC-1: Two pods fire the same slot at the same moment

**Condition:** Pods A and B both run `acquire('db-backup-daily', fireAt=02:00:00)` while no row exists, or the row has an expired lease and `last_fire_at` < 02:00.
**Expected:** Postgres serializes the upsert on the PK. Exactly one gets 1 and runs. The other gets 0, logs WARN, and writes no `job_run` row.

### EC-2: Fast job finished before the second pod fires

**Condition:** `log-stats` runs on A in 50 ms and releases (`locked_until = now()`, `last_fire_at = 10:05:00`). B fires 300 ms later with `fireAt = 10:05:00`.
**Expected:** The lease is free, but `last_fire_at < fireAt` is false, so B gets 0, logs WARN, and does not run.

### EC-3: Holder pod crashes mid-run

**Condition:** A holds `sync-drive-videos` until 10:20 and is killed at 10:16. The next fire is 10:30.
**Expected:**
- Until 10:20, `running = true` and `runNow` returns 409 on every pod.
- From 10:20 the lease is free. The 10:30 fire runs on one surviving pod.
- The interrupted run left no `job_run` row (as today).

### EC-4: Job runs longer than the lease

**Condition:** `db-backup-monthly` runs 12 min with a 5 min lease and 100 s renewals.
**Expected:** Each renewal pushes `locked_until` 5 min ahead. No other pod can take the lock while the holder is alive. Release happens at the end.

### EC-5: Lease lost (long pause)

**Condition:** The holder pauses > 5 min. Another pod takes the lock for a **new** slot. The original holder resumes.
**Expected:**
- The original holder's `renew` returns 0. It logs ERROR and stops renewing, and its body finishes.
- Its `release` changes nothing (owner check), so the new holder keeps its lock.
- This is the accepted risk in ADR-0050.

### EC-6: Same slot cannot be re-run after a lost lease

**Condition:** As EC-5, but the other pod tries the **same** `fireAt` after the lease expired.
**Expected:** `last_fire_at < fireAt` is false → 0 → it does not run.

### EC-7: Run now while a cron run is active on another pod

**Condition:** `notification-digest` runs on A. An admin clicks "Run now" on a request served by B.
**Expected:** B's `isRunning` is true via `findLocked`, so it returns 409 `error.job.running`. Nothing is scheduled.

### EC-8: Concurrent "Run now" on two pods

**Condition:** Two SUPER_ADMIN clicks reach A and B within the same millisecond, and both see the job free.
**Expected:**
- Both return 200 and schedule a MANUAL run.
- Only one `acquire` returns 1. The other logs WARN and writes nothing.
- Exactly one MANUAL `job_run` row appears.

### EC-9: Cron fire while a manual run holds the lock

**Condition:** A MANUAL run of `reconcile-payments` holds the lock when the 10:00 cron fires on any pod.
**Expected:** The lease is live → 0 → WARN, and the 10:00 slot is not run. `last_fire_at` is unchanged, and the next slot runs normally.

### EC-10: Manual run right after a cron run

**Condition:** The 10:00 slot finished. An admin clicks "Run now" at 10:01.
**Expected:** `fireAt = null`, so only the lease is checked. It runs, and `last_fire_at` stays 10:00.

### EC-11: DB unreachable at acquire

**Condition:** `acquire` throws `DataAccessException`.
**Expected:** The body does not run. The pod logs ERROR and writes no `job_run` row. The local flag is cleared and the scheduler thread survives. The next fire tries again.

### EC-12: DB error at release

**Condition:** `release` throws after the body finished.
**Expected:** The pod logs WARN. The SUCCESS/FAILED `job_run` row is still recorded. The lock expires at `locked_until` (≤ 5 min).

### EC-13: Single pod (today's prod)

**Condition:** One replica.
**Expected:**
- Every fire acquires (the row is free, the slot is new), so behavior matches today.
- The only visible difference is the INFO log line and, after a crash, up to 5 min where `running = true`.

### EC-14: Graceful restart mid-run

**Condition:** A rolling deploy stops pod A (SIGTERM) while it runs `ai-chat-embedding-sync`.
**Expected:** `@PreDestroy` runs `releaseAll(holder)`, so the new pod can run the next fire at once. The run that was cut off is not recorded, as today.

### EC-15: Concurrent requests

**Condition:** Two pods run `acquire` for the same job and the same slot at the same instant.
**Expected:** Exactly one succeeds (EC-1). The result does not depend on timing or the clock skew between pods.

---

## Acceptance Criteria

- [ ] `job_lock` is created by `202612280001-job-lock.sql` on startup; the app boots on an empty and on an existing DB
- [ ] With two `DynamicJobScheduler` instances sharing one lock store, one cron slot gives exactly one SUCCESS/FAILED `job_run` row and zero rows from the loser (Rules 1, 3; EC-1, EC-15)
- [ ] A fast job does not run twice when the second instance fires after the first released (EC-2)
- [ ] An expired lease from another holder is taken by the next slot (EC-3); the same slot is never taken twice (EC-6)
- [ ] Renewal extends the lease while running (EC-4); renew and release by a non-owner change 0 rows (Rule 6, EC-5)
- [ ] `runNow` returns 409 `error.job.running` when another instance holds the lock (EC-7)
- [ ] An `acquire` exception skips the body, writes nothing and keeps the scheduler alive (EC-11); a `release` exception still records the run (EC-12)
- [ ] Same-pod overlap still records `SKIPPED` (Rule 4)
- [ ] `@PreDestroy` releases this holder's locks (EC-14)
- [ ] Invalid lease config fails startup (FR-8)
- [ ] The SQL statements are checked once against a local Postgres 17 (two psql sessions: EC-1, EC-2, EC-6), and the result is noted in the plan
- [ ] Existing `DynamicJobScheduler`, `ScheduledJobServiceImpl` and `AdminJobController` tests pass unchanged or with only the new constructor argument
- [ ] `mvn verify` passes with coverage ≥ 90%
- [ ] `npm run test` passes (no FE change expected)

> **Assumption:** the repo has no Postgres-backed tests (no Testcontainers). The CI-level concurrency test therefore uses an in-memory `JobLockRepository` fake that mirrors the SQL rules atomically (`ConcurrentHashMap.compute`). The real SQL is checked manually against local Postgres (criterion above). Adding Testcontainers would be a new dependency and is out of scope.

---

## Open Questions

- None blocking. The lease and renewal defaults (5 min / 100 s) can be tuned in config without a code change.

---

## Version History

| Version | Date | Author | Change |
|---------|------|--------|--------|
| 1.0 | 2026-12-28 | nguyenhuuca | Initial draft; losers log WARN only (owner decision) |
