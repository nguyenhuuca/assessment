# ADR-0050: Distributed Job Lock (Postgres lease table)

## Metadata

**Status:** Accepted (2026-12-28) · **Date:** 2026-12-28 · **Deciders:** nguyenhuuca · **Tags:** scheduling, concurrency, data-model, scalability
**Related PRD:** [PRD-distributed-job-lock](../prd/PRD-distributed-job-lock.md) · **Supersedes:** N/A · **Superseded By:** N/A
**Amends:** [ADR-0023](./0023-dynamic-cron-jobs.md) D3 (the in-memory overlap guard becomes cluster-wide)

**Tech Strategy:** ✅ Follows Golden Path (PostgreSQL + Liquibase, Spring `TaskScheduler`, no new library, no `synchronized`)

---

## Context

- `DynamicJobScheduler` (ADR-0023) schedules the 12 jobs in `JobRegistry` from the `scheduled_job` table with Spring's `TaskScheduler` + `CronTrigger`. Every pod schedules every enabled job.
- The only overlap guard is a per-job `AtomicBoolean` in the memory of one pod (`DynamicJobScheduler.execute`, `guard(name)`). With N pods, each fire runs N times: duplicate `pg_dump` uploads (`db-backup-*`), duplicate digests (`notification-digest`), two concurrent passes over payment orders (`reconcile-payments`, `expire-payment-orders`), and doubled Drive / OpenAI calls (`sync-drive-videos`, `ai-chat-embedding-sync`).
- This already happens with replicas = 1: during a rolling deploy two pods are up for a short time.
- Job duration ranges from about 50 ms (`log-stats`) to several minutes (`db-backup-*`, `sync-drive-videos`).
- Pod clocks may differ by a few hundred ms. A fast job can finish and release on pod A before pod B's scheduler fires the same cron slot. A guard that only means "currently held" would then let pod B run the same slot again (PRD FR-3).
- Hikari pool is `DB_POOL_SIZE` (default 10) on a 1 vCPU VM. Holding a connection for the length of a backup is costly.
- `ScheduledJobServiceImpl.update` saves the whole `ScheduledJob` entity (`saveAndFlush`), so any runtime column added to `scheduled_job` would be overwritten by an admin PATCH.
- `job_run` keeps the newest `JobRunService.KEEP_PER_JOB = 100` rows per job (`deleteOlderThanNewest`).
- Per-row claims already make `VideoImportWorker` and `HlsTranscodeWorker` safe with N pods (`FOR UPDATE SKIP LOCKED`, `claimHls`). `ViewCountBuffer.flush` and the SSE heartbeat are per pod by nature. All four are out of scope.

---

## Decision Drivers

- **One run per fire:** at most one pod runs a given cron slot, including when the first holder has already finished (PRD FR-1, FR-3).
- **No stuck locks:** a lock held by a crashed or killed pod frees itself (FR-4).
- **Long jobs keep their lock:** a job longer than the lease is not started a second time (FR-5).
- **No held connection:** acquire, renew and release are single short statements; no DB connection stays open while the job body runs (NFR-1).
- **Postgres only:** no Redis, no new library (NFR-4, tech-strategy.md).
- **DB clock only:** all lease math on Postgres `now()` (NFR-3).
- **Small change:** stays inside `DynamicJobScheduler`; the admin API contract does not change.

---

## Considered Options

### Option 1: Lease table with fire-slot dedupe (conditional upsert)

A new table `job_lock(name PK, locked_by, locked_until, last_fire_at)`. A pod takes the lock with one `INSERT … ON CONFLICT (name) DO UPDATE … WHERE` statement. The statement succeeds only if the current lease has expired **and** the planned fire time of this run is later than `last_fire_at`. The holder renews `locked_until` on a timer while the job runs and clears it on finish. Every check is guarded by `locked_by = me`.

| Pros | Cons |
|------|------|
| Covers all drivers: per-fire dedupe, expiry, renewal | About 80 lines of new code (repository, renewal timer, holder id) |
| No connection held during the job; each statement is a few ms | Needs a well-chosen lease length and renewal interval |
| Lock state is readable by SQL (`isRunning`, debugging) | A pod that loses its lease during a very long GC pause cannot stop its running job (Runnable is not interruptible) |
| Postgres only, no dependency; same atomic-UPDATE pattern as `claimHls` | |

### Option 2: Postgres session advisory lock (`pg_try_advisory_lock`)

Take `pg_try_advisory_lock(hash(name))` on a dedicated connection, run the job, then call `pg_advisory_unlock`. Postgres frees the lock when the connection closes.

| Pros | Cons |
|------|------|
| Very little code, no table | Holds one pool connection for the whole job (minutes for a backup); several long jobs at once can drain a pool of 10 |
| Crash recovery is automatic (connection drop) | No per-fire dedupe: pod B still runs `log-stats` again after pod A unlocks (fails FR-3) |
| | Session locks with a pooled connection are fragile: unlock on a different connection is a silent no-op |
| | Lock state is not visible to `isRunning` without `pg_locks` queries |

### Option 3: ShedLock (JDBC provider)

Use `net.javacrumbs.shedlock` with `JdbcTemplateLockProvider`. Its `lockAtLeastFor` and `lockAtMostFor` settings give dedupe and expiry.

| Pros | Cons |
|------|------|
| Mature, well-known library; table and SQL provided | New dependency, not in tech-strategy.md (PRD lists it out of scope) |
| `lockAtLeastFor` covers fast-job dedupe | Built for `@SchedulerLock` on static methods; our jobs are dynamic, so it needs the programmatic `LockingTaskExecutor` |
| | `lockAtMostFor` is fixed per call; renewal needs the extra `KeepAliveLockProvider` |
| | `lockAtLeastFor` is a time window, not a fire slot: it must be tuned per cron |

### Option 4: Single scheduler pod (env flag, e.g. `JOBS_SCHEDULER_ENABLED`)

Only the pod with the flag set schedules jobs. All other pods skip `scheduleAll`.

| Pros | Cons |
|------|------|
| Trivial | No failover: if that pod dies, no job runs |
| | Breaks under a Kubernetes Deployment, where every replica gets the same env |
| | A rolling deploy still has two flagged pods for a short time |
| | `runNow` on a non-scheduler pod needs forwarding |

---

## Decision Outcome

**Chosen Option:** Option 1, lease table with fire-slot dedupe.

**Rationale:**
- Option 1 is the only option that meets every driver.
- Option 2 holds a connection for minutes on a pool of 10 and cannot dedupe a fast job's slot.
- Option 3 brings in a library the tech strategy does not list, and still needs an add-on for renewal.
- Option 4 gives up failover and does not even cover the rolling-deploy overlap.
- Option 1 reuses the atomic conditional-UPDATE pattern the codebase already trusts (`claimHls`, `claimNextDue`).
- Trade-off accepted: a little more code, and one tuning knob (the lease).

### Decisions

**D1. Separate table `job_lock`, not new columns on `scheduled_job`.**
- Schedule config and runtime lock state change for different reasons.
- `ScheduledJobServiceImpl.update` saves the whole entity, so lock columns on `scheduled_job` would be overwritten by an admin PATCH.
- Rows are created on first acquire (upsert), so a new job needs no seed row. The migration only creates the table (additive, safe during a rolling deploy).

**D2. Acquire = one conditional upsert, judged by the DB clock.**
- The statement succeeds only when the current lease has expired (`locked_until < now()`).
- For a cron run, it also needs `last_fire_at IS NULL OR last_fire_at < :fireAt`.
- On success it writes `locked_by`, `locked_until = now() + lease` and `last_fire_at = :fireAt`.
- Updated rows = 1 means this pod owns the run. 0 means another pod owns it or already ran this slot.

**D3. The fire slot is the planned execution time from the `CronTrigger`.**
- Every pod reads the same `cron` and `zone` from `scheduled_job`, so each pod computes the same planned instant for a given fire, a whole-second cron boundary. A few hundred ms of pod clock skew does not change it.
- The scheduler passes that planned instant to `execute`. How it captures the instant, for example with a delegating `Trigger`, belongs in the plan.
- Manual runs (`runNow`) have no slot. They need only an expired lease and do not change `last_fire_at`.

**D4. Lease and renewal.**
- Default lease is 5 minutes. A renewal task runs every lease/3 (100 s) while the job runs.
- Renewal sets `locked_until = now() + lease WHERE name = ? AND locked_by = me`.
- If renewal updates 0 rows, the lease was lost (for example after a long pause). The pod logs an ERROR and stops renewing. It cannot interrupt the job body.
- Both values come from configuration (`app.jobs.lock.*`). They are not per job in v1.

**D5. Release on finish, guarded by owner.**
- In `finally`: `UPDATE job_lock SET locked_until = now() WHERE name = ? AND locked_by = me`.
- A pod that no longer owns the row changes nothing.
- `last_fire_at` stays, so the slot cannot run again.

**D6. Holder id = `<hostname>-<8 random hex>`.**
- The id is generated once at JVM start.
- The hostname is the Kubernetes pod name, or the VM host, and makes logs readable.
- The random suffix keeps two JVMs on one host apart, for example during a VM deploy. It is not a secret and not PII.

**D7. Loser logs a WARN only; fail closed.**
- A pod that gets 0 rows logs one WARN line and writes **no** `job_run` row (owner decision during `/spec`, 2026-12-28). This keeps the 100-row history and "last run" on Admin → Jobs accurate.
- Same-pod overlap (the local `AtomicBoolean`) still records `SKIPPED`, as today.
- If acquire throws, for example because the DB is down, the job body does not run. The pod logs an ERROR and writes nothing.
- The in-memory `AtomicBoolean` stays as a cheap first check before the SQL.

**D8. `runNow` and `isRunning` read the cluster state.**
- `isRunning(name)` is true when the job's row has `locked_until > now()`. The admin jobs list loads every lock row in one query.
- `runNow` returns false ("already running") when the job is locked anywhere. A race between two clicks on two pods is still settled by D2.

### Quantified Impact

| Metric | Before | After | Notes |
|--------|--------|-------|-------|
| Runs per cron fire with N pods | N | 1 | Main goal |
| SQL statements per run | 0 (lock) | 2 + ⌊duration / 100 s⌋ | Acquire + release + renewals; each is a single-row PK statement, < 5 ms |
| Connections held during a job body | 0 | 0 | Renewal borrows a connection for one statement |
| Extra lock statements per day (N = 2) | 0 | ~2 × 288 for `log-stats` + < 100 for the other jobs | Negligible on PK lookups |
| Worst-case delay after a pod crash | ∞ (local only) | ≤ lease (5 min), then the next fire | |

---

## Consequences

**Positive:**
- The app can run N replicas. Rolling-deploy overlap no longer duplicates backups, digests or payment passes.
- `running` on the admin jobs page and `runNow` become correct across pods.
- Lock state can be inspected with one SQL query (`SELECT * FROM job_lock`).

**Negative:**
- Lost fires are visible only in the logs (one WARN per losing pod per fire), not in `job_run`. This avoids SKIPPED rows that would push real runs out of the 100-row per-job history, at the cost of some log noise.
- A lost lease cannot stop a running job body. Two copies are then possible, but only after a pause longer than 3 renewal periods (> 200 s).
- One more table and one more config knob (lease).
- Schedule changes still reach only the pod that served the PATCH (PRD out of scope, v2). Two pods may therefore briefly hold different crons for one job. D3 then compares different planned instants, so a job may run at both the old and the new times until the other pod restarts.

**Risks:**
- *Lease too short for a GC pause or a slow DB.* Mitigation: 5 min lease against a 100 s renewal leaves three renewals of headroom. The ERROR log on a lost lease makes it visible.
- *Fire slot capture is wrong* (for example, completion time is used instead of planned time). Then FR-3 silently breaks for fast jobs. Mitigation: a test with two schedulers and a ~50 ms job asserts exactly one SUCCESS per slot.
- *Clock skew larger than a cron period* (for example > 1 s for a per-second cron). Mitigation: ADR-0023 already forbids high-frequency crons. The planned slot comes from the cron boundary, not from the pod clock.
- *Cached-plan errors from the migration during a rolling deploy.* Mitigation: the migration is a new table only (additive), and `prepareThreshold=0` is already set.

---

## Validation

- [ ] Concurrency test: two `DynamicJobScheduler` instances sharing one lock store, same cron, a 50 ms job and a job longer than the lease → exactly one SUCCESS per slot, no `job_run` row from the other instance, no second copy of the long job (SQL checked once on local Postgres, see spec)
- [ ] Unit tests: expired lease is taken over; release and renewal by a non-owner change nothing; DB error → skipped, scheduler thread survives
- [ ] `runNow` returns "already running" when another instance holds the lock
- [ ] Coverage ≥ 90% (`api/.coverage-threshold`)
- [ ] Tech Strategy alignment confirmed (Postgres + Liquibase, no new dependency, no `synchronized`)
- [ ] Related plan document created: `docs/plans/plan-distributed-job-lock.md`

---

## Links

- [Related PRD](../prd/PRD-distributed-job-lock.md)
- [Spec](../specs/spec-distributed-job-lock.md) · [Sequence diagrams](../sequence/sequence-distributed-job-lock.md)
- [Implementation Plan](../plans/plan-distributed-job-lock.md) (TBD)
- [ADR-0023 Dynamic Cron Jobs](./0023-dynamic-cron-jobs.md)
- [ADR-0019 Admin Video Import](./0019-admin-video-import.md) (per-row claim pattern)

---

## Changelog

| Date | Author | Change |
|------|--------|--------|
| 2026-12-28 | nguyenhuuca | Initial draft |
| 2026-12-28 | nguyenhuuca | D7: losers log WARN, no SKIPPED row; link spec |
| 2026-12-28 | nguyenhuuca | Accepted; built as JL-1..JL-4 (slot rule per spec FR-3 as built) |
