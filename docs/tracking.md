# Feature Tracking

Status tracker for all PRDs, ADRs, Specs, and Plans in the project.

## Legend

| Symbol | Meaning |
|--------|---------|
| ✅ | Done — implemented and merged |
| 🔄 | In Progress — currently being worked on |
| 🔍 | In Review — plan/design ready, pending implementation start |
| 📋 | Ready — plan approved, ready to implement |
| 📝 | Draft — still being scoped or planned |
| 💡 | Proposed — decision made, not yet started |
| ⛔ | Superseded — replaced by a newer document |

---

## Feature Tracker

| Feature | PRD | ADR | Spec | Sequence | Plan | Presentation | Implemented | Notes |
|---------|-----|-----|------|----------|------|--------------|-------------|-------|
| **Use RDBMS (PostgreSQL)** | — | [0001 ✅](adr/0001-use-relational-database.md) | — | — | — | — | ✅ | Foundation |
| **Backend Architecture** | — | [0002 ✅](adr/0002-backend-architecture.md) | — | — | — | — | ✅ | Spring Boot + Virtual Threads |
| **Cache Strategy** | — | [0003 ✅](adr/0003-use-cache.md) | — | — | — | — | ✅ | Guava LRU |
| **Frontend Structure** | — | [0004 ✅](adr/0004-frontend-structure.md) | — | — | — | — | ✅ | Vanilla JS → React |
| **LRU Video Cache** | — | [0005 ✅](adr/0005-use_lru_cache_video_streaming.md) | — | — | — | — | ✅ | Video chunk caching |
| **Admin Dashboard** | — | [0007 ✅](adr/0007-admin-dashboard.md) | — | — | [Plan 🔄](plans/plan-admin-dashboard.md) | — | 🔄 | |
| **React Migration** | [PRD ✅](prd/PRD-react-migration.md) | [0008 ✅](adr/0008-react-migration.md) | — | [Seq ✅](sequence/sequence-react-migration.md) | [Plan](plans/plan-react-migration.md) | — | ✅ | |
| **Unified Video List API** | — | [0009 💡](adr/0009-unified-video-list-api.md) | — | — | — | — | 🔍 | |
| **Trivy Container Scanning** | — | [0010 ✅](adr/0010-trivy-container-scanning.md) | — | — | [Plan](plans/plan-trivy-scan.md) | — | ✅ | CI scanning |
| **Hot Video Priority** | [PRD ✅](prd/PRD-hot-video-priority.md) | [0011 ✅](adr/0011-hot-video-priority.md) | — | [Seq 📝](sequence/sequence-hot-video-priority.md) | [Plan 📋](plans/plan-hot-video-priority.md) | [PRD deck 🎤](prd/PRD-hot-video-priority.html) | 🔍 | |
| **Bitwise Permissions** | — | [0015 ✅](adr/0015-bitwise-permission-system.md) | [Spec ✅](specs/spec-bitwise-permissions.md) | — | [Plan](plans/plan-permissions-bitwise.md) | — | ✅ | AS-BUILT docs |
| **Hot Score Migration** | — | — | — | — | [Plan 📋](plans/plan-vid2-hot-score-migration.md) | — | 🔍 | |
| **File-based Hooks** | — | — | — | — | [Plan A 📋](plans/plan-a-file-based-hooks.md) · [Plan B 📋](plans/plan-b-direct-cli-spawn.md) | — | 🔍 | |
| **Bookmark Feature** | [PRD 📝](prd/PRD-bookmark-feature.md) | [0012 ✅](adr/0012-bookmark-feature-design.md) | — | [Seq ✅](sequence/sequence-bookmark-feature.md) | [Plan 📋](plans/plan-bookmark-feature.md) · [Library Collections ✅](plans/plan-library-collections.md) | — | 🔍 | ADR amended 2026-10-13: collections-first, no bookmarks table; admin public collections |
| **Watch History (v2)** | [PRD ✅](prd/PRD-watch-history-v2.md) | [0021 ✅](adr/0021-watch-history.md) | — | [Seq ✅](sequence/sequence-watch-history-v2.md) | [Plan ✅](plans/plan-watch-history-v2.md) | — | ✅ | `0a2a365` BE (table, API, recording on the view call) + `4c46791` FE (History tab, progress/resume, badges); QA-1 verified on prod 2026-10-18. Supersedes ADR-0013/0014 |
| **User Settings** | [PRD ✅](prd/PRD-user-settings.md) | [0016 ✅](adr/0016-user-settings-design.md) | [Spec ✅](specs/spec-user-settings.md) | [Seq ✅](sequence/sequence-user-settings.md) | [Plan ✅](plans/plan-user-settings.md) | — | ✅ | Pushed to main `dd45fc0`; coverage 95.91% |
| **Video Reactions (like / unlike / dislike)** | — | — | — | — | [Plan ✅](plans/plan-video-reactions.md) | — | ✅ | `28cc167`; fixes 404 on `/video/like`; per-user reactions, optional-auth GET |
| **Admin Comment Moderation** | — | — | — | — | [Plan ✅](plans/plan-admin-comment-moderation.md) | — | ✅ | `acfc953` soft remove/restore with policy reasons; `6f66b15` bulk (≤100) |
| **Comment Replies** | — | — | — | — | [Plan ✅](plans/plan-comment-replies.md) | — | ✅ | `a23950f` 2-level threads, author delete keeps others' replies; `368bf0c` reply-to-reply notifies the replied author |
| **i18n (Vietnamese + English)** | [PRD ✅](prd/PRD-i18n.md) | [0020 ✅](adr/0020-i18n-vietnamese-english.md) | — | [Seq ✅](sequence/sequence-i18n.md) | [Plan ✅](plans/plan-i18n.md) | — | ✅ | react-i18next, browser default; UI + API errors + emails + Admin. FE-1..5 + BE-1..3 done; QA-1 verified on prod by owner (recorded 2026-10-18) |
| **Collection Reorder (drag & drop)** | — | [0012 ✅](adr/0012-bookmark-feature-design.md) | — | — | [Plan ✅](plans/plan-collection-reorder.md) | — | ✅ | `position` column + `PATCH /collections/{id}/videos/{videoId}` (afterVideoId); FE "Sắp xếp" mode with @dnd-kit; new videos at the top. QA-1 verified on prod by owner (2026-10-18) |
| **Video Suggestions (+ button)** | [PRD ✅](prd/PRD-video-suggestions.md) | — | — | [Seq ✅](sequence/sequence-video-suggestions.md) | [Plan ✅](plans/plan-video-suggestions.md) | — | ✅ | Users suggest YouTube/FB links → admin approves → import pipeline; replaces legacy share; History → My suggestions; ~6.5d |
| **User Notifications** | [PRD ✅](prd/PRD-user-notifications.md) | [0017 ✅](adr/0017-user-notifications.md) | — | [Seq ✅](sequence/sequence-user-notifications.md) | [Plan ✅](plans/plan-user-notifications.md) | — | ✅ | `a11d31e` in-app + SSE (fetch + header auth) + 15-min digest; verified on prod 2026-10-03; nginx `worker_connections` 768→8192 |
| **Password Login (optional)** | [PRD ✅](prd/PRD-password-login.md) | [0018 ✅](adr/0018-password-login-option.md) | — | [Seq ✅](sequence/sequence-password-login.md) | [Plan ✅](plans/plan-password-login.md) | — | ✅ | `fd319cf` email + password next to magic link, lockout 5/15 min, `cv` session revocation; `e6d6a3f`/`63e21f0` modal + 🔑 icon; `3de7a4a` role in login response; verified on prod 2026-10-09 |
| **Admin Video Import (YouTube / Facebook → Drive)** | [PRD ✅](prd/PRD-admin-video-import.md) | [0019 ✅](adr/0019-admin-video-import.md) | — | [Seq ✅](sequence/sequence-admin-video-import.md) | [Plan ✅](plans/plan-admin-video-import.md) | — | ✅ | `795ec5e` yt-dlp → Drive (OAuth uploader) → existing cron ingests; bulk ≤20, run now / 5-min schedule slots, polling progress; `d9bddd9` FB reels; [setup guide](guides/video-import-setup-vi.md); verified on prod 2026-10-11 |
| **Drive Sync Time Filter** | — | — | — | — | [Plan ✅](plans/plan-drive-sync-time-filter.md) | — | ✅ | `cc7f8f2b` BE + `ad0adc82`/`31f01e86` FE. DRIVE_SYNC tab: server-side filter on Drive created time (`GET /files?from&to`), default last 12 h, presets 1h/12h/24h/7d/30d, All, custom from/to (VN time); orphans only under All. QA-1 verified on prod by owner (2026-10-18) |
| **Admin Drive Force Sync** | — | — | — | — | [Plan 🔄](plans/plan-admin-drive-force-sync.md) | — | 🔄 | `1e961cc` tab DRIVE_SYNC: Drive ↔ local ↔ DB states; ADMIN views, SUPER_ADMIN force-syncs (re-download + upsert, ≤50/run); unique `(source_type, source_id)`; prod E2E pending |
| **/autopilot skill (dev tooling)** | — | [ADR-0028 ✅](adr/0028-local-autopilot-auto-gates.md) | — | — | [Plan ✅](plans/plan-autopilot.md) | — | 🔄 | Built 2026-10-19 (`f8fa31ce`, `d52f6b2e`); QA-1 dry run pending. One skill chains plan → plan review → [you approve] → implement ⇄ review → QA tests ×2 → commit → [you approve push]; round caps 3, run ledger |
| **Suggestion Re-review** | — | — | — | — | [Plan ✅](plans/plan-suggestion-rereview.md) | — | ✅ | `6c16388e` BE + `29c1fd94` FE (first /autopilot run). Admin Reopen (REJECTED, or APPROVED with FAILED/CANCELLED job) → Pending; submitter re-review request after rejection (max 2, optional message). SR-QA-1 verified on prod by owner (2026-10-19) |
| **Dynamic Cron Jobs** | — | [ADR-0023 ✅](adr/0023-dynamic-cron-jobs.md) | — | — | [Plan ✅](plans/plan-dynamic-cron-jobs.md) | — | ✅ | `985ba5b5` BE + `e7b53b4f` FE (autopilot). Schedules of the 6 AppScheduler jobs in `scheduled_job`; Admin → Scheduled jobs: ADMIN views, SUPER_ADMIN edits cron/zone/enabled or runs now. Cron editor modal + tooltip (ADR-0024). Pushed `7c726f41`; prod 2026-12-28: 04:15 fires took the lock, 1 run each, 0 errors |
| **Path-based URLs** | — | [0041 ✅](adr/0041-url-routing.md) | — | — | [Plan ✅](plans/plan-url-routing.md) | — | ✅ | 2026-11-29: `/`=Explore, `/feed`, `/v/<id>`, `/library/<id>`, `/admin/<tab>`; nginx SPA fallback |
| **nginx serves HLS segments** | — | [0042 ✅](adr/0042-nginx-serves-hls-segments.md) | [Spec ✅](specs/spec-nginx-hls-segments.md) | — | [Plan ✅](plans/plan-nginx-hls-segments.md) | — | ✅ | 2026-11-29: segments from disk via nginx (server-only config), playlist stays in Spring; JVM CPU per segment → 0 |
| **Admin Search (Video Vault + Accounts)** | — | — | — | — | [Plan ✅](plans/plan-admin-search.md) | — | ✅ | 2026-12-02: AS-1..AS-3 (`0e1a5833`, `e0d7a0e7`, `fdd6cd1c`), deployed `b5f194c1`; server-side `q` (videos: title/sourceId/id + status; accounts: email), debounced search box. Owner UI check pending |
| **JDK 25 LTS (drop preview)** | — | [0043 ✅](adr/0043-jdk-25-lts.md) | — | — | [Plan ✅](plans/plan-jdk-25-upgrade.md) | — | ✅ | 2026-12-05: StructuredTaskScope (preview) → virtual-thread ExecutorService (`1aa4a7d7`), prod VM on Temurin 25.0.5.1 + OTel agent 2.34 (runtime first), build on 25 + JaCoCo 0.8.14 (`dbaf5497`), Golden Path updated |
| **Reaction & Playlist Cache** | — | — | — | — | [Plan ✅](plans/plan-reaction-playlist-cache.md) | — | ✅ | 2026-12-05: playlist (10 min), reaction counts (60 s) and library (10 min) caches, no transaction on hits, DB pool 20. Load test Run 4: peak ≈ 414 req/s (was ≈ 297), 0 HTTP 500, CPU is the new limit |
| **AI Help Docs** | [PRD ✅](prd/PRD-ai-help-docs.md) | [0045 ✅ amend](adr/0045-ai-analytics-read-only-tools.md) | — | [Seq ✅](sequence/sequence-ai-help-docs.md) | [Plan ✅](plans/plan-ai-help-docs.md) | — | ✅ | 2026-12-10: live; 27 vi help docs (docs/help, mkdocs "Help") → 216 chunks in pgvector help_chunks; `search_help` for all chat users (audience from role); eval 20/20 after one doc fix; 4–10 s per answer (follow-ups HD-F2..F4) |
| **AI Admin Analytics** | [PRD ✅](prd/PRD-ai-admin-analytics.md) | [0045 ✅](adr/0045-ai-analytics-read-only-tools.md) | [Spec ✅](specs/spec-ai-admin-analytics.md) | [Seq ✅](sequence/sequence-ai-admin-analytics.md) | [Plan ✅](plans/plan-ai-admin-analytics.md) | — | ✅ | 2026-12-10: live for admins in the AI chat (10 read-only aggregate tools, streamed function calling, kill switch `AI_ANALYTICS_ENABLED`); answers matched SQL on prod; 3–7 s per analytics answer |
| **AI Video Chat** | [PRD ✅](prd/PRD-ai-video-chat.md) | [0044 ✅](adr/0044-ai-video-chat-pgvector.md) | [Spec ✅](specs/spec-ai-video-chat.md) | [Seq ✅](sequence/sequence-ai-video-chat.md) | [Plan ✅](plans/plan-ai-video-chat.md) | — | ✅ | 2026-12-09: AC-0..AC-8 deployed; pgvector on prod, 70/70 videos embedded, chat live for the Harness target group `TestChatAIUsers` only (flag `ai_video_chat_enabled`, emails); first token 2.8–3.5 s (target ≤ 2 s) |
| **HLS on Cloudflare R2** | [PRD 📝](prd/PRD-hls-r2-migration.md) | — | — | — | — | — | 📝 | Scoped 2026-12-06: move HLS segments of existing videos to R2 (per video + bulk from Admin), public bucket on a custom domain, playlist stays on Spring; goal = no segment traffic through the VM |
| **Cold Start Warm-up** | — | — | — | — | [Plan ✅](plans/plan-cold-start-warmup.md) | — | ✅ | Done 2026-12-06 (Run 8): warm-up + graceful stop, view counts batched in memory, nginx limit_conn 200 (server-only) + app safety net; errors after restart 65 % → 28 % fast 503s, p50 0.3 s, no collapse; < 5 % not met (JIT CPU on 1 vCPU) |
| **Gradle Build (Maven → Gradle)** | — | [0040 📝](adr/0040-gradle-build.md) | — | — | [Plan 📋](plans/plan-gradle-migration.md) | — | 🔍 | Planned 2026-11-23: GR-0..GR-4; Kotlin DSL + wrapper, same JAR name, coverage gate from `.coverage-threshold`. ADR Proposed |
| **Headless Autopilot** | — | [0022 ✅](adr/0022-headless-autopilot.md) + [0025 ✅](adr/0025-autopilot-auto-gates.md) | — | — | [Plan ✅](plans/plan-autopilot-headless.md) | — | ✅ | Label `autopilot` on an issue → draft PR with plan → `/approve` → build on the PR branch → owner merges. Opt-in labels `autopilot:auto-merge` / `autopilot:auto` skip Gate 2 / both gates (ADR-0025, needs secret `AUTOPILOT_MERGE_TOKEN`). First run issue #26 → PR #27 merged 2026-10-19 (3 workflow fixes on the way: allowlist, foreground workers, mandatory code review + cost comment) |
| **In-App Report** | [PRD ✅](prd/PRD-in-app-report.md) | [0026 ✅](adr/0026-in-app-report.md) | [Spec 📋](specs/spec-in-app-report.md) | [Seq ✅](sequence/sequence-in-app-report.md) | [Plan ✅](plans/plan-in-app-report.md) | — | ✅ | Report menu above Settings (ADMIN/SA) → GitHub issue with `autopilot` via the owner's fine-grained PAT; auto labels SA only; 5/h per user + 10 autopilot reports/24 h. Done IR-1..IR-7 (`ca21f28e`..`1cde69c8`); live on prod 2026-10-21. D7 webhook state ([plan](plans/plan-report-webhook-state.md)): done WH-1..WH-5 (`5582b2fc`, `90dd0a78`), live 2026-10-21. Closed-issue notification to the reporter ([plan](plans/plan-report-closed-notify.md)): built RN-1..RN-3 (`801dcb9f`, `b3030e52`) |
| **Contributor Autopilot Permissions** | [PRD 📝](prd/PRD-contributor-autopilot-permissions.md) | [0030 ✅](adr/0030-contributor-autopilot-permissions.md) | [Spec ✅](specs/spec-contributor-autopilot-permissions.md) | [Seq ✅](sequence/sequence-contributor-autopilot-permissions.md) | [Plan ✅](plans/plan-contributor-autopilot-permissions.md) | — | ✅ | New `CONTRIBUTOR` role (Report only); SA grants per-account bits `AUTOPILOT_AUTO_MERGE` / `AUTOPILOT_AUTO` to CONTRIBUTOR or ADMIN; checked in `ReportServiceImpl` against the DB; shared cap 10/24 h. Amends ADR-0026. Spec drops `@HasPermission(ADMIN)` on report endpoints. Done CA-1..CA-6 (`e1eeb892`..`102fced0`) by autopilot ([report](reports/autopilot-2026-10-23-contributor-autopilot-permissions.md)); owner prod check pending |
| **HLS Streaming** | [PRD ✅](prd/PRD-hls-streaming.md) | [0031 ✅](adr/0031-hls-streaming.md) | [Spec ✅](specs/spec-hls-streaming.md) | [Seq ✅](sequence/sequence-hls-streaming.md) | [Plan ✅](plans/plan-hls-streaming.md) | — | ✅ | Opt-in HLS per video (SUPER_ADMIN toggle), single-job stream-copy worker with ffprobe + disk guard, Harness flag `hls_streaming_enabled` decides if `hlsUrl` is offered; Range stays as fallback. Replaces the deleted ADR-0006 draft. Done HL-1..HL-7 (`5c485b5f`..`64d66721`) by autopilot ([report](reports/autopilot-2026-10-24-hls-streaming.md)); prod verified 2026-10-24 (49/60 videos H.264, 11 VP9 need re-import; HLS + Range fallback checked in browser) |
| **Basic PWA** | — | — | — | — | [Plan ✅](plans/plan-pwa-basic.md) | — | ✅ | Hand-written service worker (navigation shell + hashed assets only; API/video never intercepted), installable manifest + iOS meta, "new version" banner from polled `version.json`. No new dependency. Built by autopilot ([report](reports/autopilot-2026-10-24-pwa-basic.md)); owner install check pending |
| **Web Push** | [PRD 📝](prd/PRD-web-push.md) | [0032 💡](adr/0032-web-push.md) | — | — | — | — | 💡 | Daily new-video digest (19:00 VN, text only) + admin alerts (import DONE/FAILED, HLS ERROR) for signed-in users; standard Web Push + VAPID implemented in-house on JCA (no new dependency); CTR tracking. Next: approve ADR, `/spec` |
| **Spring Boot 4.1 Upgrade** | [PRD ✅](prd/PRD-spring-boot-4-upgrade.md) | [0033 ✅](adr/0033-spring-boot-4-upgrade.md) | [Spec ✅](specs/spec-spring-boot-4-upgrade.md) | [Seq ✅](sequence/sequence-spring-boot-4-upgrade.md) | [Plan ✅](plans/plan-spring-boot-4-upgrade.md) | — | ✅ | 3.5.0 (OSS EOL 2026-06-30) → 4.1.x on Java 24; direct Jackson 3 migration, jjwt → `jjwt-orgjson`, BOM owns versions; JSON wire format semantically unchanged (order may change), old JWTs stay valid, no schema change. Plan: SB4-1..SB4-5 (baseline tests, jjwt-orgjson, internal Jackson 3 on 3.5, then the 4.1.2 bump). Done SB4-1 `08e8127f`, SB4-2 jjwt-orgjson `02fe8707`, SB4-4 Boot 4.1.2 + Jackson 3 `6f42137d` (SB4-3 folded in) by autopilot ([report](reports/autopilot-2026-10-28-sb4-boot4.md)). SB4-5: prod start clean (Liquibase 0 pending, no migrator renames → migrator removed `9e0d298d`), mock-test 22/22, owner smoke pass; 7-day watch closed early by owner 2026-10-29 |
| **Frontend Dependency Upgrade** | [PRD ✅](prd/PRD-frontend-deps-upgrade.md) | [0034 ✅](adr/0034-frontend-deps-upgrade.md) | [Spec 📋](specs/spec-frontend-deps-upgrade.md) | [Seq ✅](sequence/sequence-frontend-deps-upgrade.md) | [Plan ✅](plans/plan-frontend-deps-upgrade.md) | — | ✅ | All 27 outdated webapp packages to latest in one commit: Vite 8 + plugin-react 6, Vitest 5, jsdom 29, ESLint 10, react-hooks 7, React 19.3; CI (deploy-web, autopilot) on Node 22; unused FontAwesome removed; hls.js exact pin 1.7.4. Plan: FD-1..FD-6 (in-range bumps, FontAwesome removal, build/test toolchain, lint toolchain, Node 22 + docs, land), squashed into one commit. Built by autopilot as `82be7105` ([report](reports/autopilot-2026-10-29-frontend-deps-upgrade.md)): npm outdated empty, 655/655 tests, main chunk 248.37 kB gzip, audit 16 → 1 moderate; react-hooks 7 rules set-state-in-effect/refs/immutability briefly at warn, then all 23 lint warnings fixed and rules back to error (`6ed44dde`); flaky admin comment selection bug fixed (`d212e176`); jsdom stays 29 (30 needs Node ≥ 22.22.2/24.15). Deploy Frontend green on Node 22, owner prod smoke pass 2026-10-29 |
| **Collection-Only Videos** | [PRD ✅](prd/PRD-collection-only-videos.md) | [0035 ✅](adr/0035-collection-only-videos.md) | [Spec ✅](specs/spec-collection-only-videos.md) | [Seq ✅](sequence/sequence-collection-only-videos.md) | [Plan ✅](plans/plan-collection-only-videos.md) | — | ✅ | Research videos out of the feed, search and Explore hero but playable from collections, watch history and direct links. `visibility` enum (FEED, COLLECTION_ONLY, HIDDEN) replaces `is_hide` in one release with owner-approved downtime; Import form option; Admin "Add to collection"; deep-link fallback inserts a non-feed video at slide 0. Plan: CO-1..CO-7 + CO-F1 (atomic backend schema switch, admin endpoint, import, 3 FE tasks, land in two pushes). CO-1..CO-3 `02376098`, CO-4..CO-6 `488e285f` built by autopilot ([report](reports/autopilot-2026-10-30-collection-only-videos.md)); 380 QA tests ×2 green. Landed in two pushes; UI fixes (badge stack, title column, ⋮ row menu) `b2415b8f`; CO-F1 removed the legacy `{hidden}` body `352b428a`; owner prod smoke (CO-7) passed 2026-10-31 |
| **Admin Bulk Actions** | [PRD ✅](prd/PRD-admin-bulk-actions.md) | [0036 ✅](adr/0036-admin-bulk-actions.md) | — | [Seq ✅](sequence/sequence-admin-bulk-actions.md) | [Plan ✅](plans/plan-admin-bulk-actions.md) | — | ✅ | Multi-select + bulk bar on Video Vault/Flagged (status, visibility, delete, add to collection), Accounts (role, permission bit, delete), Suggestions (approve, reject), Imports (cancel, retry). One `POST …/bulk` per resource; per-row transactions through the existing single-row services (ADR-0036). Comments keep their bulk; Drive Sync already bulk; Scheduled Jobs out of scope. Plan: BK-1..BK-12. BK-1..BK-11 built by /swarm-execute in 3 waves (2026-11-01), each wave reviewed (fixes 7664769f, 2f2e38bf, e7b228a7, d489d42b); BE `mvn verify` + 750 FE tests green; deployed prod-119, owner prod smoke per tab passed 2026-11-02 (BK-12) |
| **SePay Payments** | [PRD 📝](prd/PRD-sepay-payments.md) | [0037 📝](adr/0037-sepay-bank-transfer-payments.md) | — | [Seq 📝](sequence/sequence-sepay-payments.md) | [Plan ✅](plans/plan-sepay-payments.md) | — | 🔄 | Donations (guest + user) and Premium plans paid by VietQR; SePay bank-transfer webhook (HMAC) + reconciliation job; admin Donations tab + notifications; entitlement `users.premium_until` only, no gated features yet. Plan: PAY-1..PAY-10. PAY-1..4, 6..9 + security fixes built by /swarm-execute (2026-11-12); PAY-5 reconcile deferred (v2 UUID vs webhook numeric id); PAY-10 launch pending |
| **Payment Provider Abstraction** | — | [0038 ✅](adr/0038-payment-provider-abstraction.md) | — | — | [Plan ✅](plans/plan-payment-provider-abstraction.md) | — | ✅ | `PaymentProvider` port + registry; SePay becomes the first adapter; neutral ingestion/reconcile; `sepay_transactions` → `payment_transactions` (provider + string tx id). Switching vendor = one adapter package + config. Plan: PP-1..PP-6 |
| **Admin Video Size** | — | — | — | — | [Plan ✅](plans/plan-admin-video-size.md) | — | ✅ | File size column (`video_sources.file_size`, ingest + one-time backfill) shown in the admin Video Vault, Total Size stat card; VS-1..VS-9; prod-132 smoke OK 2026-11-12 |
| **DB Backup to Google Drive** | [PRD ✅](prd/PRD-db-backup-google-drive.md) | [0039 ✅](adr/0039-db-backup-google-drive.md) | [Spec ✅](specs/spec-db-backup-google-drive.md) | [Seq ✅](sequence/sequence-db-backup-google-drive.md) | [Plan ✅](plans/plan-db-backup-google-drive.md) | — | ✅ | Daily/weekly/monthly `pg_dump -Fc` of prod (PostgreSQL 17.5) uploaded to a private Drive folder via the OAuth Drive client; retention 7/4/12 by `appProperties` tier; alert email on failure; manual restore runbook. In-process job via `JobRegistry`/`scheduled_job`; host `pg_dump` 17 installed by the owner; no encryption in v1 (accepted risk). Manual prod dump 134 KB OK 2026-11-17. Plan: DB-1..DB-8. DB-1..DB-6 built by /swarm-execute 2026-11-17 (mvn verify green); restore [runbook](guides/runbook-db-restore.md); DB-8: deployed 820aa201, prod boot OK, owner ran backups OK 2026-11-17; restore drill pending (first quarterly drill) |
| **Job Run History** | — | — | — | — | [Plan ✅](plans/plan-job-run-history.md) | — | ✅ | `job_run` table: every scheduled-job run (SCHEDULE/MANUAL, SUCCESS/FAILED/SKIPPED, duration, masked error) kept 100 per job; Admin → Jobs last run survives restarts and each job expands to its 20 latest runs. Deployed 325e865c 2026-11-18, history shown in a modal (d81ff63b); prod records runs OK |
| **Agent Evolve Loop (self-improvement)** | — | [0027 ✅](adr/0027-agent-self-improvement-loop.md) | — | — | [Plan ✅](plans/plan-agent-evolve.md) | — | ✅ | Local `/evolve`: metrics signals → path allowlist + seeded-bug eval gate (`scripts/evolve.mjs`) → owner approves. Compress (D6) cuts duplicate/dead/stale text. Weekly headless workflow back 2026-10-22 with staged proposals ([ADR-0029](adr/0029-headless-evolve-staging.md)). First evolution: reviewer rule for assumptions about unchanged code, case `2026-10-19-swallowed-job-exceptions` caught 0/3 → 3/3 |
| **Link Preview (Open Graph)** | — | [0047 ✅](adr/0047-link-preview-open-graph.md) | — | — | — | — | ✅ | 2026-12-22: live (97c0bdde + nginx); `GET /v1/funny-app/link-preview/v/{id}` (OG HTML, escaped, 404 for hidden); nginx routes crawler UAs of `/v/{id}` to it (server-only, block in ADR) |
| **Video Categories** | — | [0048 ✅](adr/0048-video-categories.md) | — | — | [Plan ✅](plans/plan-video-categories.md) | — | ✅ | 2026-12-25: live (e2379a1b); table `video_categories` + `video_sources.category_id` (SET NULL), admin tab DANH MỤC + per-row/bulk category, Explore cards from `GET /video-stream/categories` |
| **MFA Secret Encryption** | — | [0049 ✅](adr/0049-mfa-secret-encryption.md) | — | — | — | — | ✅ | 2026-12-26: live (17504c5c); `users.mfa_secret` AES-256-GCM via `MfaSecretConverter`, key `MFA_ENC_KEY` in prod env, startup pass encrypted the existing secret (0 plaintext rows left) |
| **Distributed Job Lock** | [PRD ✅](prd/PRD-distributed-job-lock.md) | [0050 ✅](adr/0050-distributed-job-lock.md) | [Spec ✅](specs/spec-distributed-job-lock.md) | [Seq ✅](sequence/sequence-distributed-job-lock.md) | [Plan ✅](plans/plan-distributed-job-lock.md) | — | ✅ | Cluster-wide lease lock in Postgres `job_lock` so each `DynamicJobScheduler` cron fire runs on one pod only (fire-slot dedupe, 5 min lease + 100 s renewal, owner-checked release). Lock losers log WARN, no `job_run` row. No new dependency. JL-1..JL-6 built 2026-12-28 (mvn verify green, LINE 96.5%; two local instances on one DB: 1 run per fire). Prod check pending |

---

## Status Summary

### ✅ Done (23)
- [Spring Boot 4.1 Upgrade](plans/plan-spring-boot-4-upgrade.md)
- [Basic PWA](plans/plan-pwa-basic.md)
- [HLS Streaming](plans/plan-hls-streaming.md)
- [Use RDBMS](adr/0001-use-relational-database.md)
- [Backend Architecture](adr/0002-backend-architecture.md)
- [Cache Strategy](adr/0003-use-cache.md)
- [Frontend Structure](adr/0004-frontend-structure.md)
- [LRU Video Cache](adr/0005-use_lru_cache_video_streaming.md)
- [Trivy Container Scanning](adr/0010-trivy-container-scanning.md)
- [Bitwise Permissions](adr/0015-bitwise-permission-system.md)
- [React Migration](prd/PRD-react-migration.md)
- [User Settings](adr/0016-user-settings-design.md)
- [Video Reactions](plans/plan-video-reactions.md)
- [Admin Comment Moderation](plans/plan-admin-comment-moderation.md)
- [Comment Replies](plans/plan-comment-replies.md)
- [User Notifications](adr/0017-user-notifications.md)
- [Password Login](adr/0018-password-login-option.md)
- [Admin Video Import](adr/0019-admin-video-import.md)
- [Watch History (v2)](adr/0021-watch-history.md)
- [i18n Vietnamese + English](plans/plan-i18n.md)
- [Drive Sync Time Filter](plans/plan-drive-sync-time-filter.md)
- [Suggestion Re-review](plans/plan-suggestion-rereview.md)
- [Headless Autopilot](plans/plan-autopilot-headless.md)

### 🔄 In Progress (5)
- [Admin Video Size](plans/plan-admin-video-size.md)
- [SePay Payments](plans/plan-sepay-payments.md)
- [Collection-Only Videos](plans/plan-collection-only-videos.md)
- [/autopilot skill](plans/plan-autopilot.md)
- [Admin Dashboard](plans/plan-admin-dashboard.md)
- [Admin Drive Force Sync](plans/plan-admin-drive-force-sync.md)

### 🔍 In Review (7)
- [Admin Bulk Actions](plans/plan-admin-bulk-actions.md)
- [Video Suggestions](plans/plan-video-suggestions.md)
- [Unified Video List API](adr/0009-unified-video-list-api.md)
- [Hot Video Priority](plans/plan-hot-video-priority.md)
- [Hot Score Migration](plans/plan-vid2-hot-score-migration.md)
- [File-based Hooks](plans/plan-a-file-based-hooks.md)
- [Bookmark Feature](plans/plan-bookmark-feature.md)

### 💡 Proposed / No Plan Yet (1)
- [Web Push](prd/PRD-web-push.md)

---

## ADR Status Summary

| # | ADR | Status |
|---|-----|--------|
| 0001 | Use Relational Database | ✅ Accepted |
| 0002 | Backend Architecture | ✅ Accepted |
| 0003 | Cache Strategy | ✅ Accepted |
| 0004 | Frontend Structure | ✅ Accepted |
| 0005 | LRU Video Cache | ✅ Accepted |
| 0007 | Admin Dashboard | ✅ Accepted |
| 0008 | React Migration | ✅ Accepted |
| 0009 | Unified Video List API | 💡 Proposed |
| 0010 | Trivy Container Scanning | ✅ Accepted |
| 0011 | Hot Video Priority | ✅ Accepted |
| 0012 | Bookmark Feature Design | ✅ Accepted (amended 2026-10-13) |
| 0013 | Watch History Design (baseline) | ⛔ Superseded by 0021 |
| 0014 | Watch History Design (Opus) | ⛔ Superseded by 0021 |
| 0015 | Bitwise Permission System | ✅ Accepted |
| 0016 | User Settings Design | ✅ Accepted |
| 0017 | User Notifications | ✅ Accepted |
| 0018 | Password Login Option | ✅ Accepted |
| 0019 | Admin Video Import | ✅ Accepted |
| 0020 | i18n Vietnamese + English | ✅ Accepted |
| 0021 | Watch History | ✅ Accepted |
| 0022 | Headless Autopilot (GitHub Actions) | ✅ Accepted |
| 0023 | Dynamic Cron Jobs | ✅ Accepted |
| 0024 | cronstrue for Cron Text | ✅ Accepted |
| 0025 | Opt-in Auto Gates for Headless Autopilot | ✅ Accepted |
| 0026 | In-App Report → GitHub Issues | ✅ Accepted |
| 0027 | Agent Self-Improvement Loop | ✅ Accepted |
| 0028 | Opt-in Auto Gates for Local Autopilot | ✅ Accepted |
| 0029 | Headless Evolve With Staged Proposals | ✅ Accepted |
| 0030 | Granted Autopilot Labels for Contributors and Admins | ✅ Accepted |
| 0031 | Opt-in HLS Streaming per Video, Behind a Feature Flag | ✅ Accepted |
| 0032 | Web Push Notifications with VAPID, Sent from the Backend | 💡 Proposed |
| 0033 | Upgrade to Spring Boot 4.1 with a Direct Jackson 3 Migration | ✅ Accepted |
| 0035 | Video Visibility Enum (FEED, COLLECTION_ONLY, HIDDEN) Replaces is_hide | ✅ Accepted |
| 0040 | Build the Backend with Gradle Instead of Maven | 💡 Proposed |
| 0041 | Path-Based URLs for Every Page and Video (React Router) | ✅ Accepted |
| 0042 | nginx Serves HLS Segments Straight From Disk | ✅ Accepted |
| 0049 | Encrypt TOTP (MFA) Secrets at Rest (AES-256-GCM converter) | ✅ Accepted |
| 0050 | Distributed Job Lock (Postgres lease table) | ✅ Accepted |

---

*Last updated: 2026-11-02 — admin bulk actions done (BK-12 prod smoke pass); 2026-11-01 — admin bulk actions BK-1..BK-11 built; PRD approved + ADR-0036 accepted; 2026-10-31 — collection-only videos done (CO-7 prod smoke pass, CO-F1 352b428a); 2026-10-30 — collection-only CO-1..CO-6 built by autopilot (02376098, 488e285f), push pending; collection-only videos PRD approved + ADR-0035 accepted + spec + sequence + plan; 2026-10-29 — frontend dependency upgrade done (82be7105, prod smoke pass); Frontend dependency upgrade PRD approved + ADR-0034 accepted + spec + sequence + plan; Spring Boot 4.1 upgrade done (SB4-5 prod smoke pass, migrator removed); 2026-10-28 — SB4-2 + SB4-4 (Spring Boot 4.1.2, Jackson 3) built by autopilot; SB4-1 JSON contract baseline landed by autopilot; Spring Boot 4.1 upgrade PRD approved + ADR-0033 accepted + spec + sequence + plan; 2026-10-25 — Web Push PRD drafted + ADR-0032 proposed; 2026-10-24 — basic PWA (service worker, install, new-version banner) built by autopilot; HLS streaming PRD approved + ADR-0031 accepted + spec, sequence, plan; HL-1..HL-7 built and landed by autopilot (old ADR-0006 draft and plan removed); 2026-10-23 — contributor autopilot permissions PRD drafted + ADR-0030 accepted; 2026-10-22 — headless Evolve workflow back with staged proposals (ADR-0029); opt-in `--auto` / `--auto-push` for local autopilot (ADR-0028); 2026-10-20 — in-app report PRD + ADR-0026 accepted; opt-in auto gates for headless autopilot (ADR-0025); dynamic cron jobs (ADR-0023) built by autopilot; /autopilot skill built; suggestion re-review built by its first run; ADR-0008 and ADR-0012 marked Accepted; Admin Drive force sync implemented (prod E2E pending); password login (ADR-0018) and admin video import (ADR-0019) verified on prod*
