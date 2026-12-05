# Plan: Upgrade to JDK 25 LTS (drop preview)

| Field | Value |
|-------|-------|
| Status | ✅ Done (2026-12-05): prod on Temurin 25.0.5.1, jar built for 25 (`dbaf5497`) |
| Date | 2026-12-05 |
| Size | Small feature (~1–2 days): ADR + plan, no PRD |
| Decision | [ADR-0043](../adr/0043-jdk-25-lts.md) |

## Current state (explored 2026-12-05)

| Where | Today |
|-------|-------|
| `api/pom.xml` | `java.version 24` (:23), compiler `release/source/target 24` (:364, :372-373), `--enable-preview` in compiler (:374) and surefire `argLine` (:268); JaCoCo 0.8.13 (:280); parent Spring Boot 4.1.2 |
| `api/Dockerfile` | `eclipse-temurin:24-jre` (:1-2) |
| `api/entrypoint.sh` | `--enable-preview` in `JAVA_OPTS` (:2) |
| CI | `funnyapp-ci.yml`: branch filter `use_jdk_24` (:5), setup-java temurin `24` (:45-49, and :116-120 labelled "JDK 21"); `autopilot.yml` temurin `24` (:178-179) |
| Prod VM (server-only) | `/opt/jdk/jdk-24` = Temurin `24+36`; `/opt/funnyapp/startServer.sh` sets `JAVA_HOME=/opt/jdk/jdk-24` and runs `java --enable-preview … -javaagent:grafana-opentelemetry-java.jar` (agent **2.16.0**); jar deploy, no Docker on prod; 4.7 GB disk free |
| Preview code | `StructuredTaskScope` only: `utils/TaskUtils.java` (`runAll`, `runAllIgnoreError`, `runSingle`; `runAllIgnoreError` used by `ReportServiceImpl:247`), `VideoStorageServiceImpl.downloadFileFromFolder` (:153) |
| Managed deps (Boot 4.1.2) | Lombok 1.18.48, Byte Buddy 1.18.15, Mockito 5.23.0, Hibernate 7.4.13, Liquibase 5.0.4, compiler plugin 3.15.0, surefire 3.5.6 — all Java 25 ready |
| Docs naming 24 | `CLAUDE.md` (:52, :91), `AGENTS.md`, `README.md`, `.claude/rules/tech-strategy.md` (+ mirror `docs/claude/rules/tech-strategy.md`), `docs/claude/index.md`, `docs/README.md`, `docs/guides/claude-guide-{en,vi}.md`, `CLAUDE_GUIDE.md`, `landing/canh-labs.com/index.html`. Historical ADRs/reports stay as written |

## Key constraint: jar ↔ JDK lockstep

A jar compiled with `--enable-preview` on 24 does not load on 25, and a jar compiled for 25 does not load on 24. CD deploys every push to `main` automatically. The order below keeps every step deployable and reversible:

```
JV-1 (no preview, still release 24)  ──deploy──▶ runs on JDK 24 (prod today)
JV-2 install JDK 25 + new OTel agent on VM, switch JAVA_HOME ──▶ same jar now on JDK 25
JV-3 build release 25 (pom, JaCoCo, Dockerfile, CI)           ──deploy──▶ jar for 25 on JDK 25
JV-4 docs / Golden Path / ADR Accepted
```

Rollback: JV-2 → point `JAVA_HOME` back to `jdk-24` and restart. JV-3 → revert the commit (the JV-1 jar runs on 24 and 25).

## Tasks

| ID | Task | Acceptance criteria | Blocked by |
|----|------|--------------------|-----------|
| JV-1 | **Remove preview code** (still `release 24`): rewrite `TaskUtils` on `Executors.newVirtualThreadPerTaskExecutor()` — `runAll` cancels the other futures on the first failure and throws that failure (unwrap `ExecutionException`), `runAllIgnoreError` returns one `Result` per task in order, `runSingle` runs on a virtual thread; `VideoStorageServiceImpl.downloadFileFromFolder` uses a platform-thread executor and waits for all (interrupt handling as today). Remove `--enable-preview` from pom compiler + surefire and `entrypoint.sh` | `grep -r StructuredTaskScope api/src` empty; `TaskUtilsTest` extended: all succeed (order kept), one fails → first failure thrown and a slow sibling is cancelled, ignore-error mix, `runSingle` runs on a virtual thread, interrupt → `InterruptedException`/flag kept; Drive download test still green; `mvn verify` green, coverage ≥ 90 %; deploy → prod starts (with its `--enable-preview` flag still present, harmless) and Drive sync job + report state refresh work | — |
| JV-2 | **Prod runtime to JDK 25** (server-only, owner go-ahead): download Temurin 25 JDK (latest 25.0.x, checksum verified) to `/opt/jdk/jdk-25`; upgrade `grafana-opentelemetry-java.jar` to the latest release (keep the old one as `.bak`); back up `startServer.sh`, set `JAVA_HOME=/opt/jdk/jdk-25`, remove `--enable-preview`; restart in a quiet window | `java -version` of the running process = 25.0.x; `/actuator/health/liveness` 200; log has "Tomcat started" and no `UnsupportedClassVersion`/agent errors; traces/metrics still arrive in Grafana; `/v/48` plays (HLS + Range); one scheduled job run OK; no VT hang after 10 min (memory: prod VT deadlock) | JV-1 deployed |
| JV-3 | **Build on 25**: pom `java.version`/`release` 25 (drop separate `source`/`target`), JaCoCo 0.8.14; Dockerfile `eclipse-temurin:25-jre`; `funnyapp-ci.yml` setup-java `25` (both steps, fix "JDK 21" label, drop `use_jdk_24` branch filter); `autopilot.yml` `25` | `mvn verify` green on local JDK 25 and in CI; coverage ≥ 90 %; Sonar step runs (if its Java analyzer rejects 25, record it and keep the step non-blocking); deployed jar has class version 69 and starts on prod | JV-2 |
| JV-4 | **Docs & Golden Path**: `tech-strategy.md` (+ mirror) Runtime "JDK 25 (LTS)", remove the `--enable-preview` Maven block and the Testing note; `CLAUDE.md` (:52, :91), `AGENTS.md`, `README.md`, `docs/README.md`, `docs/claude/index.md`, guides, `CLAUDE_GUIDE.md`, landing page; ADR-0043 → Accepted; ADR-0040/plan-gradle-migration: toolchain 25 and no preview; `docs/tracking.md`; memory note (server-only `jdk-25` path) | `grep -rn "JDK 24\|Java 24\|enable-preview"` only in historical docs; mkdocs build + `check-docs-lists.py` OK | JV-3 |

## Not in scope

- Re-adopting structured concurrency (wait until it is final).
- Gradle migration (ADR-0040) — independent; whichever lands second carries the version.
- GC or heap tuning: keep the ergonomic GC (Serial on 1 vCPU, as on 24) and today's `MAX_HEAP`/`MIN_HEAP` and `jdk.virtualThreadScheduler.*` flags; compare memory after JV-2.

## Notes

- `startServer.sh` on the VM holds the Grafana OTLP credential in plain text. Not part of this plan, but JV-2 touches the file: keep its mode root-only and do not copy it into the repo or logs.
