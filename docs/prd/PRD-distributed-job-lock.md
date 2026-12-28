# PRD: Distributed Job Lock (one instance per scheduled job run)

<!--
Product Requirements Document
Filename: docs/prd/PRD-distributed-job-lock.md
Owner: nguyenhuuca
Handoff to: Architect (/architect)
Related Skills: scope, planning-artifacts
-->

## Overview

**Status:** Approved
**Author:** nguyenhuuca
**Date:** 2026-12-28
**Version:** 1.0
**Tracking:** N/A (add a `docs/tracking.md` row once approved)
**PR-FAQ:** N/A (internal ops/reliability feature, single owner, no end-user surface)
**Stakeholders:** nguyenhuuca (owner, ops, admin)

## Problem Statement

Recurring jobs are scheduled by `DynamicJobScheduler` (ADR-0023) from the `scheduled_job` table: 12 jobs in `JobRegistry`, including `db-backup-daily/weekly/monthly`, `sync-drive-videos`, `notification-digest`, `notification-retention`, `expire-payment-orders`, `reconcile-payments` and `ai-chat-embedding-sync`. The only guard against two runs at once is a per-job `AtomicBoolean` held **in the memory of one pod** (`DynamicJobScheduler.execute`). The class Javadoc says "One replica only".

Prod runs one replica today (HPA 1-1), so this is correct now. Running two or more pods (scale-out, or the overlap during a rolling deploy) makes every pod schedule the same cron, and each pod sees its own guard as free. Every job then runs once **per pod**:

- `db-backup-*`: duplicate `pg_dump` uploads to Google Drive, double load on a 1 vCPU VM, and retention pruning racing itself.
- `notification-digest`: users get the digest email or push twice.
- `reconcile-payments` / `expire-payment-orders`: two passes over the same payment orders at the same time (row locks prevent corruption, but the work and the external SePay API calls are doubled).
- `sync-drive-videos` / `ai-chat-embedding-sync`: duplicate Drive and OpenAI calls (cost) and contention on the same rows.

The owner needs a guarantee that, at any moment and for any given scheduled fire, **only one instance in the cluster runs a job**, so the app can scale beyond one pod without these side effects.

### Evidence

**Quantitative Evidence:**
- 12 jobs are registered in `JobRegistry`, and none has a cross-pod guard. With N pods each fire runs N times, so `log-stats` alone (every 5 min) would run 288 × N times a day instead of 288.
- A rolling deploy already runs 2 pods for a short window. A cron that fires in that window (e.g. `db-backup-daily`) runs twice even with replicas = 1.

**Qualitative Evidence:**
- Code observation: `DynamicJobScheduler` Javadoc says "One replica only: a change applies to this pod". The limitation is known but not enforced.
- Contrast: `VideoImportWorker` and `HlsTranscodeWorker` already claim work per row (`FOR UPDATE SKIP LOCKED`, `claimHls`), so they are safe with N pods. The dynamic jobs are the remaining gap.

## Goals & Success Metrics

| Goal | Metric | Target |
|------|--------|--------|
| No duplicate runs | `job_run` rows with result SUCCESS/FAILED per (job, scheduled fire) with N ≥ 2 pods | Exactly 1 |
| Losers are visible | Pods that do not get the lock log one WARN line and write no `job_run` row | 100% of lost fires logged; 0 extra `job_run` rows |
| Proven by test | Integration test running 2 schedulers against one Postgres | Passes in CI, fails without the lock |
| No regression on 1 pod | Existing `DynamicJobScheduler` tests and today's single-pod behaviour | Unchanged, all green |

## User Stories

### Owner / ops (nguyenhuuca)

- As the owner, I want each scheduled job to run on only one pod per fire, so that I can scale to several pods without duplicate backups, emails or payment passes.
  - Acceptance: with 2 schedulers on one DB and the same cron, one fire gives exactly one SUCCESS/FAILED `job_run` row, and the other scheduler logs a WARN.
- As the owner, I want a lock held by a pod that crashed to free itself, so that a dead pod never blocks a job forever.
  - Acceptance: a lock whose lease has expired is taken by the next fire on another pod. No manual DB cleanup is needed.
- As the owner, I want a long job (backup, Drive sync) to keep its lock while it is still running, so that another pod does not start a second copy halfway through.
  - Acceptance: a job running longer than the initial lease is not started on another pod while its holder is alive.

### Admin (ADMIN / SUPER_ADMIN on the jobs page)

- As an admin, I want "Run now" to refuse when the job is already running on **any** pod, so that I cannot start a duplicate by clicking on a different pod.
  - Acceptance: `POST .../admin/jobs/{name}/run` returns the existing "already running" error when another pod holds the lock.
- As an admin, I want the "running" flag on the jobs page to reflect the whole cluster, so that the page does not say "idle" while another pod runs the job.
  - Acceptance: `ScheduledJobDto.running` is true when any pod holds a live lock for that job.

## Requirements

### Functional Requirements

| ID | Requirement | Priority | Notes |
|----|-------------|----------|-------|
| FR-1 | Before running a job (cron or manual), the pod must acquire a cluster-wide lock for that job name; without it, the run does not start | Must Have | Applies in `DynamicJobScheduler.execute` |
| FR-2 | A pod that does not get the lock logs one WARN line and writes **no** `job_run` row (same-pod overlap still records `SKIPPED` as today) | Must Have | Owner decision 2026-12-28 (v1.1; was "record SKIPPED") |
| FR-3 | The same scheduled fire must not run twice, **even if the first pod already finished and released the lock** before a second pod (clock skew, scheduling delay) tries | Must Have | A fast job like `log-stats` (~50 ms) makes this real; e.g. keep the last fired slot, or a minimum hold time. Mechanism → ADR |
| FR-4 | The lock has a lease (expiry). A lock whose lease has expired can be taken by another pod | Must Have | Recovery after a crash or kill -9 |
| FR-5 | While a job runs, its holder renews the lease, so a job longer than the lease keeps its lock | Must Have | Backups and Drive sync can run for minutes |
| FR-6 | On finish (success or failure), the holder releases the lock; release by a pod that no longer owns the lock has no effect | Must Have | Owner check: `locked_by = me` |
| FR-7 | `runNow` returns false ("already running") when any pod holds a live lock for the job | Must Have | Keeps the current API contract |
| FR-8 | `isRunning(name)` reports the cluster-wide state | Should Have | Feeds `ScheduledJobDto.running` |
| FR-9 | Lock rows are created by a Liquibase migration (one per job in `scheduled_job`) or created on demand; a new job needs no manual step | Should Have | Migration in `api/src/main/resources/db/changelog/sql/` |
| FR-10 | Log at INFO which pod (hostname/pod name) acquired each run, and at DEBUG when a pod loses | Nice to Have | Helps debugging; no PII |

### Non-Functional Requirements

| ID | Requirement | Target |
|----|-------------|--------|
| NFR-1 | Performance | Acquire / renew / release each a single short SQL statement (< 50 ms p95); no DB connection held during the job body |
| NFR-2 | Availability | If the DB is unreachable when acquiring, the run is skipped (fail closed) and logged; the scheduler thread never dies |
| NFR-3 | Correctness | Time comparisons use the DB clock (`now()`), never the pod clock |
| NFR-4 | Infrastructure | PostgreSQL only; no Redis, ZooKeeper or new library (tech-strategy.md, ADR-0003) |
| NFR-5 | Concurrency | No `synchronized` (tech-strategy.md); safe with virtual threads |
| NFR-6 | Testing | Line coverage stays ≥ 90% (`api/.coverage-threshold`); regression test with 2 schedulers |
| NFR-7 | Security | Lock table is internal; no new endpoint, no secrets; pod identity in logs is a hostname only |

## Scope

### In Scope

- Cluster-wide lock for all jobs run by `DynamicJobScheduler`, for both `JobTrigger.SCHEDULE` and `JobTrigger.MANUAL` (`runNow`).
- Lease with expiry, renewal while running, and release on finish.
- A WARN log line (no `job_run` row) for the losing pod(s).
- Cluster-wide `isRunning` / `runNow` behaviour.
- Liquibase migration for the lock storage.
- Unit tests and an integration test with two scheduler instances on one Postgres.

### Out of Scope

- Syncing schedule changes across pods: a PATCH of cron/zone/enabled still reschedules only the pod that served it; other pods pick it up on restart (v2).
- Leader election (one pod owning all scheduling) (v2).
- Redis, ShedLock, Quartz or any new library or infrastructure.
- Admin UI showing which pod holds a lock.
- `VideoImportWorker` and `HlsTranscodeWorker` polls: already safe through per-row claims.
- Per-pod jobs that must keep running on every pod: `ViewCountBuffer.flush` (in-memory buffer of that pod) and the SSE heartbeat in `InMemorySsePublisher`.

## Dependencies

| Dependency | Owner | Status | Risk |
|------------|-------|--------|------|
| ADR-0023 dynamic cron jobs (`DynamicJobScheduler`, `JobRegistry`) | nguyenhuuca | Done | Low |
| Job run history (`job_run`, `JobRunService`) | nguyenhuuca | Done | Low |
| PostgreSQL + Liquibase | nguyenhuuca | Done | Low |
| ADR for the lock mechanism (lease table vs advisory lock vs other) | nguyenhuuca | Not started | Med |

## Risks & Mitigations

| Risk | Likelihood | Impact | Mitigation |
|------|------------|--------|------------|
| A fast job runs twice because pod A released before pod B tried (clock skew) | H (with N ≥ 2) | M | FR-3: dedupe per scheduled fire, not only by "currently held" |
| Lease too short: a GC pause or slow DB lets another pod take a lock still in use | M | H | FR-5 renewal at a fraction of the lease; lease length per job or a safe default; holder checks ownership on renew and stops renewing if lost |
| Lease too long: a crashed pod blocks the job until expiry | M | L | Moderate default lease plus renewal; next fire after expiry recovers |
| N-1 WARN log lines per fire (e.g. `log-stats` × 288/day per extra pod) | M | L | Accepted log noise; no `job_run` growth, so the 100-row history and "last run" stay accurate |
| DB unavailable → no job runs | L | M | Fail closed by design; health check and logs already alert on DB loss |
| Pods' clocks differ | M | L | NFR-3: all lease math on DB `now()` |
| Postgres cached-plan errors on a migration during rolling deploy | L | M | Additive migration only (new table); `prepareThreshold=0` is already set |

## Open Questions

- [ ] Lock mechanism: lease table with conditional `UPDATE` vs `pg_try_advisory_lock` vs other (decide in ADR; owner leans to a lease table without a held connection).
- [ ] How to dedupe one scheduled fire across pods (FR-3): store the last fired slot, or a minimum hold time?
- [ ] Default lease length and renewal interval; one global value or per job (`scheduled_job` column)?
- [ ] Pod identity source: `HOSTNAME` env (Kubernetes pod name) vs a random id per JVM start.

## Appendix

### Mockups/Wireframes

N/A (no UI change; the jobs page already shows `running` and run history).

### Research

- Code: `api/src/main/java/com/canhlabs/funnyapp/jobs/DynamicJobScheduler.java` (local `AtomicBoolean` guard), `jobs/JobRegistry.java` (12 job names), `entity/JobRun.java`, `service/impl/ScheduledJobServiceImpl.java` (`runNow`, `running`).
- Existing safe patterns: `repo/VideoImportJobRepository.java` (`FOR UPDATE SKIP LOCKED`), `repo/VideoSourceRepository.java` (`claimHls` atomic UPDATE).
- Related decision: [ADR-0023 Dynamic Cron Jobs](../adr/0023-dynamic-cron-jobs.md).

---

## Approval

| Role | Name | Date | Status |
|------|------|------|--------|
| Product | nguyenhuuca | | Pending |
| Engineering | nguyenhuuca | | Pending |
| Design | N/A | | N/A |

---

## Next Steps & Handoffs

After PRD approval:

1. [ ] **Architect Review**: choose the lock mechanism
   - Trigger: `/architect`
   - Output: ADR (`docs/adr/0050-distributed-job-lock.md`)

2. [ ] **UI/UX Designer**: N/A (no UI change)

3. [ ] **Spec + sequence diagrams**: `/spec`
   - Output: `docs/specs/spec-distributed-job-lock.md`, `docs/sequence/sequence-distributed-job-lock.md`

4. [ ] **Engineering Estimate**: Implementation Plan (`docs/plans/plan-distributed-job-lock.md`)

5. [ ] **Track it**: add the feature row to `docs/tracking.md`

**Related Artifacts**:
- ADR: [ADR-0050 Distributed Job Lock](../adr/0050-distributed-job-lock.md) (Proposed)
- Design Spec: N/A
- Spec: [spec-distributed-job-lock](../specs/spec-distributed-job-lock.md), sequence: [sequence-distributed-job-lock](../sequence/sequence-distributed-job-lock.md)
- Implementation Plan: TBD

---

## Version History

| Version | Date | Author | Changes |
|---------|------|--------|---------|
| 1.0 | 2026-12-28 | nguyenhuuca | Initial draft |
| 1.1 | 2026-12-28 | nguyenhuuca | FR-2: lock losers log WARN only, no SKIPPED row (decided during /spec) |
