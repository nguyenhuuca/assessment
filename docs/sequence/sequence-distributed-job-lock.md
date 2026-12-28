# Sequence Diagrams: Distributed Job Lock

- **PRD:** [PRD-distributed-job-lock](../prd/PRD-distributed-job-lock.md)
- **ADR:** [0050-distributed-job-lock](../adr/0050-distributed-job-lock.md)
- **Spec:** [spec-distributed-job-lock](../specs/spec-distributed-job-lock.md)
- **Status:** As-built (2026-12-28)

## 1. Cron fire on two pods (happy path)

Both pods fire the same cron slot. One acquires and runs. The other logs a WARN and records nothing (spec Rules 1 and 3, EC-1).

```mermaid
sequenceDiagram
    autonumber
    participant A as Pod A DynamicJobScheduler
    participant B as Pod B DynamicJobScheduler
    participant L as JobLockRepository
    participant DB as PostgreSQL job_lock
    participant J as AppScheduler job body
    participant R as JobRunService

    Note over A,B: CronTrigger fires fireAt=02:00:00 on both pods
    A->>A: local AtomicBoolean CAS ok
    B->>B: local AtomicBoolean CAS ok
    A->>L: acquire(name, holderA, 300s, 02:00:00)
    L->>DB: INSERT ... ON CONFLICT DO UPDATE WHERE lease expired AND last_fire_at < fireAt
    DB-->>L: 1 row
    L-->>A: 1 (taken)
    B->>L: acquire(name, holderB, 300s, 02:00:00)
    L->>DB: same upsert (waits on PK row lock)
    DB-->>L: 0 rows
    L-->>B: 0
    B->>B: clear local flag, log WARN, no job_run row
    A->>A: start renewal every 100s
    A->>J: task.run()
    J-->>A: done
    A->>R: record(SUCCESS)
    A->>L: release(name, holderA)
    L->>DB: UPDATE SET locked_until=now() WHERE locked_by=holderA
    A->>A: cancel renewal, clear local flag
```

## 2. Fast job: late pod after release (EC-2)

The lease is already free, but the slot was already run, so the late pod does not run it.

```mermaid
sequenceDiagram
    autonumber
    participant A as Pod A
    participant B as Pod B (clock +300ms)
    participant DB as PostgreSQL job_lock

    A->>DB: acquire(log-stats, fireAt=10:05:00)
    DB-->>A: 1 (last_fire_at=10:05:00)
    A->>A: run 50 ms, record SUCCESS
    A->>DB: release (locked_until=now())
    B->>DB: acquire(log-stats, fireAt=10:05:00)
    Note over DB: locked_until < now() true, but last_fire_at < fireAt false
    DB-->>B: 0
    B->>B: log WARN, skip
```

## 3. Long job with renewal, then holder crash (EC-3, EC-4)

```mermaid
sequenceDiagram
    autonumber
    participant A as Pod A
    participant B as Pod B
    participant DB as PostgreSQL job_lock

    A->>DB: acquire(sync-drive-videos, fireAt=10:00)
    DB-->>A: 1 (locked_until=10:05)
    loop every 100s while running
        A->>DB: renew WHERE locked_by=holderA AND locked_until >= now()
        DB-->>A: 1 (locked_until = now()+5m)
    end
    Note over A: killed at 10:16 (last renewal 10:15, locked_until=10:20)
    B->>DB: findLocked() (admin page)
    DB-->>B: [sync-drive-videos] so running=true, runNow gives 409
    Note over DB: 10:20 lease expires
    B->>DB: acquire(sync-drive-videos, fireAt=10:30)
    DB-->>B: 1
    B->>B: run normally
```

## 4. Run now while another pod runs the job (EC-7, EC-8)

```mermaid
sequenceDiagram
    autonumber
    actor U as SUPER_ADMIN
    participant FE as Browser (AdminJobsTab.jsx)
    participant API as AdminJobController
    participant S as ScheduledJobServiceImpl
    participant B as Pod B DynamicJobScheduler
    participant DB as PostgreSQL job_lock

    U->>FE: click Run now
    FE->>API: POST /v1/funny-app/admin/jobs/notification-digest/runs (JWT)
    API->>S: runNow(name)
    S->>B: runNow(name)
    B->>DB: SELECT name FROM job_lock WHERE locked_until > now()
    DB-->>B: [notification-digest] (held by Pod A)
    B-->>S: false
    S-->>API: CustomException 409 error.job.running
    API-->>FE: 409 ResultErrorInfo
    FE-->>U: toast "Job đang chạy"
    Note over B,DB: If both pods saw it free (EC-8), both schedule a MANUAL run and acquire() lets only one run
```

## 5. Failure paths: DB down at acquire, lost lease (EC-5, EC-11)

```mermaid
sequenceDiagram
    autonumber
    participant A as Pod A
    participant C as Pod C
    participant DB as PostgreSQL job_lock

    C->>DB: acquire(...)
    DB--xC: DataAccessException
    C->>C: log ERROR, clear flag, body NOT run, no job_run row

    Note over A: long pause > lease
    C->>DB: acquire(job, next fireAt)
    DB-->>C: 1 (lease of A expired)
    A->>DB: renew(job, holderA)
    DB-->>A: 0
    A->>A: log ERROR lost lock, stop renewal (body keeps running)
    A->>DB: release(job, holderA)
    DB-->>A: 0 rows (owner check, C keeps its lock)
```

## 6. Graceful shutdown (EC-14)

```mermaid
sequenceDiagram
    autonumber
    participant K as Kubernetes / stopServer.sh
    participant A as Pod A DynamicJobScheduler
    participant DB as PostgreSQL job_lock
    participant N as New pod

    K->>A: SIGTERM
    A->>DB: releaseAll(holderA)  @PreDestroy
    DB-->>A: n rows
    N->>DB: acquire(job, next fireAt)
    DB-->>N: 1 (no waiting for lease)
```
