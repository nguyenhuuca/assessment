# TASKS.md

Format: `[ ]` pending · `[~]` in progress · `[x]` done

---

## Feature: Admin Dashboard — Content & Account Management

**ADR:** `artifacts/adr_admin_dashboard.md`  
**Plan:** `artifacts/plan_admin_dashboard.md`  
**Design:** `stitch_admin.png`

---

### Phase 1 — DB & Entity Foundation

- [x] **BE-1** Create migration `202504300001-add-user-role.sql` — add `role VARCHAR(20) NOT NULL DEFAULT 'USER'` to `users`
- [x] **BE-1** Create migration `202504300002-add-video-status.sql` — add `status VARCHAR(20) NOT NULL DEFAULT 'PUBLISHED'` to `video_sources`
- [x] **BE-2** Create `enums/UserRole.java` (`USER`, `ADMIN`)
- [x] **BE-2** Create `enums/VideoStatus.java` (`PUBLISHED`, `PENDING`, `FLAGGED`)
- [x] **BE-3** Add `UserRole role` field to `entity/User.java`
- [x] **BE-3** Add `VideoStatus status` field to `entity/VideoSource.java`

### Phase 2 — Auth: JWT Role Claim

- [x] **BE-4** Add `String role` field to `dto/UserDetailDto.java`
- [x] **BE-5** Update `JwtProvider.generatePayload()` — include `role` claim
- [x] **BE-5** Update `JwtProvider.convertValue()` — read `role` claim back into dto
- [x] **BE-6** Update `JWTAuthenticationFilter` — build `GrantedAuthority` list from role (replace `Collections.emptyList()`)
- [x] **BE-7** Update `WebSecurityConfig` — change `/admin/**` from `authenticated()` to `hasRole("ADMIN")` on `/v1/funny-app/admin/**`

### Phase 3 — Backend Admin API

- [x] **BE-8** Create `dto/AdminVideoDto.java` — `id, title, thumbnailPath, creatorEmail, status, viewCount, createdAt`
- [x] **BE-8** Create `dto/AdminAccountDto.java` — `id, email, role, mfaEnabled, createdAt`
- [x] **BE-8** Create `dto/AdminStatsDto.java` — `totalVideos, totalUsers, pendingCount, flaggedCount`
- [x] **BE-9** Create `service/AdminVideoService.java` interface
- [x] **BE-9** Create `service/impl/AdminVideoServiceImpl.java` — `getVideos`, `updateStatus`, `deleteVideo`, `getStats`
- [x] **BE-10** Create `service/AdminAccountService.java` interface
- [x] **BE-10** Create `service/impl/AdminAccountServiceImpl.java` — `getAccounts`, `updateRole`, `deleteAccount` (with self-action guard)
- [x] **BE-11** Create `web/AdminController.java` — `@PreAuthorize("hasRole('ADMIN')")` at class level, 7 endpoints
- [x] **BE-repo** Add `countByStatus` + `findAllByStatus(Pageable)` to `VideoSourceRepository`

### Phase 4 — Frontend

- [x] **FE-1** Update `AuthContext.jsx` — expose `user.isAdmin` from `/user/me` response
- [x] **FE-2** Update `AppShell.jsx` — add Admin to `SIDE_NAV` with `requiresAdmin: true` guard
- [x] **FE-3** Create `src/api/admin.js` — 7 API functions
- [x] **FE-4** Create `src/hooks/useAdmin.js` — React Query hooks (queries + mutations)
- [x] **FE-5** Create `src/components/admin/AdminView.jsx` — tabs container + stat cards
- [x] **FE-6** Create `src/components/admin/AdminVideoTable.jsx` — table with status badges + actions
- [x] **FE-7** Create `src/components/admin/AdminAccountTable.jsx` — table with role badges + actions
- [x] **FE-8** Update `src/styles/index.css` — add `.admin-*` CSS classes

---

## Dependency Order

```
BE-1 → BE-2/3 → BE-4/5/6 → BE-7 → BE-8 → BE-9/10 → BE-11
                    ↓
               FE-1 → FE-2
BE-11 → FE-3/4 → FE-5/6/7 ← FE-8 (parallel)
```

---

## Feature: Video Reactions (Like / Unlike / Dislike)

**Plan:** `docs/plans/plan-video-reactions.md`
**Fixes:** 404 on `POST /v1/funny-app/video/like` (endpoint never existed)

- [x] **BE-R1** Migration `202610010001-create-video-reactions.sql` + `ReactionType` enum + `VideoReaction` entity + `VideoReactionRepository` (native upsert, count by reaction)
- [x] **BE-R2** `ReactionSummaryDto`, `ReactionRequest`, `VideoReactionService` + impl + Mockito tests — depends on BE-R1
- [x] **BE-R3** `VideoReactionController` GET/PUT/DELETE `/videos/{videoId}/reaction` + security (writes require JWT) + `@WebMvcTest` + `mvn verify` — depends on BE-R2
- [x] **FE-R1** `api.put`, `api/reactions.js`, remove `videosApi.like/unlike`, `useVideoReaction` hook (optimistic + rollback) + tests — parallel, integrates after BE-R3
- [x] **FE-R2** Rewrite `VoteButtons.jsx` (like/unlike/dislike/switch, guest guard, no silent catch) + tests + lint/build — depends on FE-R1
- [ ] **QA-R1** Manual E2E (persist after reload, multi-user counts, guest), update Trello [9]/[10] + `docs/tracking.md` — depends on BE-R3, FE-R2

---

## Feature: Admin Comment Moderation (Content Manager → COMMENTS)

**Plan:** `docs/plans/plan-admin-comment-moderation.md`

- [x] **CM-1** Migration `202610020001-add-comment-moderation.sql` (status + moderation_* cols, index) + `CommentStatus`/`CommentModerationReason` enums + entity fields + repo `JpaSpecificationExecutor`, `countByStatus`
- [x] **CM-2** Public `getNestedComments` hides removed (placeholder when it has replies) + `CommentNode.removed` + tests — depends on CM-1
- [x] **CM-3** `AdminCommentService` + `GET /admin/comments` (filters, paging, batch video titles) + `PATCH /admin/comments/{id}/moderation` (REMOVE/RESTORE, reason, note, @AuditLog) + stats + tests + `mvn verify` — depends on CM-1
- [x] **CM-4** `admin.js` + hooks + `AdminCommentTable` (filters, remove modal w/ reason, restore) + COMMENTS tab + stat card + CommentPanel placeholder + tests/lint/build — contract-first, integrates after CM-3
- [x] **CM-6** Bulk moderation: `PATCH /admin/comments/moderation` (≤100 ids, REMOVE/RESTORE, @AuditLog) + checkbox select / select-all page + bulk bar (Gỡ / Khôi phục / Bỏ chọn) + tests
- [ ] **CM-5** E2E on prod (remove → hidden → restore), 403 for non-admin, AUDIT log check, update `docs/tracking.md` — depends on CM-2, CM-3, CM-4

---

## Feature: Comment Replies

**Plan:** `docs/plans/plan-comment-replies.md`

- [x] **RC-1** BE: validate `parentId` (exists 404, same video 400, VISIBLE 400, bad UUID 400), normalize to thread root, `content` `@Size(max=2000)` + tests
- [x] **RC-2** BE: migration `202610020002-comment-status-deleted.sql`, `CommentStatus.DELETED`, owner delete with replies → soft DELETED placeholder (no cascade of others' replies), `CommentNode.deleted`, admin RESTORE on DELETED → 400 + tests + `mvn verify` — after RC-1
- [x] **RC-3** FE: `comments.post(..., parentId)`, `CommentItem` + `CommentThread`, 2-level threads, collapse after 2, inline reply box (`@name` prefill, Esc/Enter), removed/deleted placeholders + tests/lint/build — contract-first
- [x] **RC-4** FE admin: `↳ Reply` tag, DELETED filter/badge, hide Restore for DELETED + tests — after RC-2
- [ ] **RC-5** Prod E2E (reply, reply-to-reply, owner delete keeps replies, admin remove reply), update `docs/tracking.md` — after all

---

## Feature: User Notifications

**PRD:** `docs/prd/PRD-user-notifications.md` · **ADR:** `docs/adr/0017-user-notifications.md` · **Plan:** `docs/plans/plan-user-notifications.md`

- [x] **NT-1** Migration `notifications` + entity + owner-scoped repo (grouped upsert, mark-all, retention delete) + `UserSettingsRepository.findByUserId`
- [x] **NT-2** Events (`CommentRepliedEvent`, `CommentRemovedEvent`) + `NotificationEventListener` (AFTER_COMMIT, @Async virtual threads, recipients, grouping, never throws) + tests — after NT-1
- [x] **NT-3** `NotificationController` list / unread-count / read / read-all (owner-only, 404 for others) + tests — after NT-1
- [x] **NT-4** SSE: `NotificationPublisher` + `InMemorySsePublisher` (cap 5/user, 30-min timeout, 25 s heartbeat, gauge) + `/notifications/stream` header auth + tests — after NT-3
- [x] **NT-5** Email digest every 15 min (notify_email, ≤50% daily budget, emailed_at) + 90-day retention job + tests — after NT-1
- [x] **NT-6** FE: `sseStream.js` parser, `useNotificationStream` (fetch + header, backoff, stop on 401), polling fallback, bell + dropdown, deep link `?v=&c=` with highlight + tests — contract-first
- [x] **NT-7** Prod E2E (two accounts, restart reconnect, digest), optional nginx stream location, update `docs/tracking.md` — after all
  - Verified on prod 2026-10-03 by owner with two accounts (reply, reply-to-reply after fix 368bf0c, badge). Grouping per thread keeps the badge at 1 per thread by design (ADR-0017).

---

## Feature: Optional Email + Password Login

**PRD:** `docs/prd/PRD-password-login.md` · **ADR:** `docs/adr/0018-password-login-option.md` (Accepted) · **Plan:** `docs/plans/plan-password-login.md`

- [x] **PW-1** ~~Prod pre-check~~ (no legacy passwords — owner-confirmed 2026-10-07), migration (`password_set_at`, `failed_login_count`, `locked_until`, `credentials_version`), `User` fields (`@Builder.Default`), `app.auth.password-login-enabled`, `PasswordPolicy` (10–72 bytes, no email part, common list), BCrypt 12
- [x] **PW-2** `POST /user/login` + lockout (5 fails → 15 min) + generic `INVALID_CREDENTIALS` + remove legacy auto-register path in `/user/join` + tests — after PW-1
- [x] **PW-3** `PUT/DELETE /user/password` (current pw / OTP rules, policy codes, new JWT, security email, per-user `passwordEnabled`) + tests — after PW-1
- [x] **PW-4** JWT `cv` claim + `CredentialsVersionCache` + filter rejects revoked tokens (`TOKEN_REVOKED`) + tests — after PW-1
- [x] **PW-5** FE: `PasswordInput`, password login modal (🔑 icon in header, forgot → link), Settings set/change/remove, global `TOKEN_REVOKED` logout + tests — contract-first
- [x] **PW-6** Prod E2E verified by owner 2026-10-09; `docs/tracking.md` + mkdocs nav updated
  - Follow-up: `3de7a4a` login response now carries `role` (admin menu appeared only after F5)
  - [ ] `/security-auditor` review of the diff — not run yet

---

## Feature: Admin Video Import (YouTube / Facebook → Drive)

**PRD:** `docs/prd/PRD-admin-video-import.md` (draft) · **ADR:** `docs/adr/0019-admin-video-import.md` (Proposed) · **Plan:** `docs/plans/plan-admin-video-import.md`

- [x] **VI-0** PoC 2026-10-10: SA upload → 403 `storageQuotaExceeded` ⇒ OAuth uploader; owner created OAuth client + refresh token, env set on server
- [x] **VI-1** Migration `video_import_jobs`, entity/repo (`claimNextDue` SKIP LOCKED), `AppProperties.videoImport`, `ImportUrlValidator`, `TitleSanitizer` + tests
- [x] **VI-2** `YtDlpClient` (metadata, download, progress parse, timeouts, error codes) + `DriveUploader` (resumable, progress) + tests — after VI-0, VI-1
- [x] **VI-3** `VideoImportService`, `VideoImportWorker` (concurrency 1, wake-up, interrupted reset), `/admin/video-imports` API (history kept forever, bulk max 20) + tests — after VI-1, VI-2
- [x] **VI-4** FE tab "Import Video": bulk form, now/schedule, preview title, job table with polling progress, actions + tests — contract-first
  - Security review (2026-10-10): no Critical/High; fixed Medium (child env allowlist, dir-size cap + `!is_live`, preview rate limit + metadata semaphore) and Low (kill descendants, log sanitizing, `--no-cache-dir`, `--socket-timeout`)
  - Not verified locally: native SQL on Postgres, real yt-dlp/Drive run → covered by VI-5 E2E
- [x] **VI-5** Host ops, prod E2E (verified 2026-10-11), security review (2026-10-10), tracking + docs; ADR-0019 Accepted


---

## Feature: Admin Drive Force Sync (Drive ↔ local ↔ DB; ADMIN views, SUPER_ADMIN syncs)

**Plan:** `docs/plans/plan-admin-drive-force-sync.md` (Approved 2026-10-11)

- [x] **FS-0** Prod check 2026-10-11: 0 duplicate `(source_type, source_id)` rows in `video_sources` (run by owner) → unique index is safe
- [x] **FS-1** Unique index migration, `upsertDriveSource`, `DriveFileLocks`, `DriveVideoDownloader` (temp `.part` + atomic move + cache eviction; cron reuses it) + tests — after FS-0
- [x] **FS-2** `DriveSyncService` (folder listing + states, single in-memory run, folder-membership check, per-file progress) + tests — after FS-1
- [x] **FS-3** `AdminDriveSyncController` `/admin/drive-sync` (GETs `hasRole('ADMIN')`, `POST /runs` `hasRole('SUPER_ADMIN')`) + permission tests — after FS-2
- [x] **FS-4** FE tab `DRIVE_SYNC` (all admins view; select/FORCE_SYNC SA only): table + states, select, FORCE_SYNC, polling progress + tests — contract-first
  - Fix found by test: `@HasPermission` is a meta `@PreAuthorize`, so the SA POST inlines the permission check into one `@PreAuthorize` (two would be a 500)
- [ ] **FS-5** Prod E2E, `/security-auditor`, tracking + docs — after FS-3, FS-4

---

## Feature: Drive Sync Time Filter (relative + specific time on the DRIVE_SYNC tab)

**Plan:** `docs/plans/plan-drive-sync-time-filter.md` (Approved 2026-10-18) · server-side range on Drive `createdTime`, default last 12 h, orphans only under "All"

- [x] **BE-1** `GET /files?from&to` (ISO instants, 400 on from > to), Drive `q` with `createdTime`, filtered DB lookup, `orphansChecked` flag + tests — `cc7f8f2b`
- [x] **FE-1** `utils/timeRange.js` (`toRangeParams`, presets 1h/12h/24h/7d/30d, VN-time custom range), `getDriveSyncFiles(params)`, `useDriveSyncFiles(filter)` + tests — contract-first, parallel to BE-1 — `ad0adc82`
- [x] **FE-2** `DriveTimeFilter` control + panel wiring (default 12 h, refetch per change, clear selection, orphan note) + vi/en strings + tests — after FE-1; push only after BE-1 is deployed — `31f01e86`
- [x] **QA-1** Prod smoke (default 12 h, presets, All + orphans, custom range, FORCE_SYNC) — verified by owner 2026-10-18

---

## Feature: Library Collections (replaces Bookmarks)

**ADR:** `docs/adr/0012-bookmark-feature-design.md` (amended 2026-10-13) · **Plan:** `docs/plans/plan-library-collections.md`

- [x] **BE-1** Migration, `VideoCollection` / `VideoCollectionItem` entities + repos — `50ade4e`
- [x] **BE-2** DTOs + `VideoCollectionService` (lazy default "Xem sau", duplicate/cap 409, admin public collections) — `50ade4e`
- [x] **BE-3** `VideoCollectionController`, optional-auth public GETs, WebMvc tests — `50ade4e`
- [x] **FE-1** `api/collections.js` + `hooks/useCollections.js` — `50ade4e`
- [x] **FE-2** `AddToCollectionModal` + "Lưu" button in `VideoSwiper` — `50ade4e`
- [x] **FE-3** `LibraryView` (public + mine, detail, CRUD, `?l=` deep link) — `50ade4e`
  - Follow-ups: `d27cdcc` adversarial review fixes; `e4018c6` search/add inside a collection; `2dc702c` "Phát" plays the whole list; `60428a0` dropped the legacy "Video riêng tư" section; `b677d60` titles on tiles
- [ ] **QA-1** Local E2E + prod smoke (guest opens `?l=` link, hidden video disappears) — not recorded in the plan

---

## Feature: Collection Reorder (drag & drop)

**Plan:** `docs/plans/plan-collection-reorder.md` · **ADR:** `docs/adr/0012-bookmark-feature-design.md` (no new ADR)

- [x] **BE-1** Migration `position` (backfill newest-first, new index) + repo ordering / add-at-top / `renumber` — `6a0a5849`; migration + `renumber` verified on prod Postgres (2026-10-18)
- [x] **BE-2** `moveVideo` service + `MoveVideoRequest` + `PATCH /collections/{id}/videos/{videoId}` + i18n errors — `33f82e64`
- [x] **FE-1** `collectionsApi.moveVideo` + `useMoveCollectionItem` (optimistic + rollback) + `moveAfterId` util — `9c53b409`
- [x] **FE-2** `@dnd-kit` "Sắp xếp" mode in `CollectionDetail` (pointer/touch/keyboard) + tech-strategy entry — `d0be64ee` (bundle +17.8 kB gz); push after BE-2 is deployed
- [x] **QA-1** Prod smoke by owner: health, `GET /collections/public`, drag reorder on desktop + mobile, reload keeps order, "Phát" order (2026-10-18)

---

## Feature: i18n (Vietnamese + English)

**PRD:** `docs/prd/PRD-i18n.md` · **ADR:** `docs/adr/0020-i18n-vietnamese-english.md` (Accepted) · **Plan:** `docs/plans/plan-i18n.md`

- [x] **FE-1** Foundation: i18next, `VI | EN` switcher, `<html lang>`, `Accept-Language`, parity test — `e445a03`
- [x] **FE-2** Core UI: AppShell, video, explore, modals, common — `ae99e44`
- [x] **FE-3** Library, comments, notifications — `ae99e44`
- [x] **FE-4** Auth + Settings, language row synced with `user_settings.locale` — `8d7d97e`, `9155ec3`
- [x] **FE-5** Admin — `ae99e44`
- [x] **BE-1** `MessageSource` + `LocaleResolver`, `ResultErrorInfo.code`, localized errors — `9bb06bd`
- [x] **BE-2** `user_settings.locale` migration + `PATCH /user/settings` validation — `9bb06bd`
- [x] **BE-3** Localized emails (magic link, password notice, digest) — `749617c`
- [x] **QA-1** E2E + prod smoke in both languages (emails, no mixed chrome) — verified by owner, recorded 2026-10-18

---

## Feature: Video Suggestions (+ button) and History → My suggestions

**PRD:** `docs/prd/PRD-video-suggestions.md` · **Plan:** `docs/plans/plan-video-suggestions.md`

- [x] **BE-1** Migration, entity, enums, repo, `VideoSuggestionService` (submit, mine, list, approve, reject) — `c11041a`
- [x] **BE-2** User + admin controllers, permissions, rate limits — `c11041a`
- [x] **BE-3** Notifications (approved / rejected / live), `SuggestionNotificationListener` — `c11041a`
- [x] **FE-1** `SuggestVideoModal` on the + button, removed legacy `ShareModal` — `ed23c5e`
- [x] **FE-2** Admin `SUGGESTIONS` tab (approve with title override, reject with reason) — `ed23c5e`
- [x] **FE-3** Notification rendering for the three types — `ed23c5e`
- [x] **FE-4** History page with "My suggestions" — `ed23c5e`
  - Follow-ups: `d01ced7` History redesign (Stitch); `1843c44` real thumbnail for suggestions that are live
- [ ] **QA-1** Local E2E + prod smoke (suggest → approve → ingest → 3 notifications) — not recorded in the plan

---

## Feature: Watch History v2

**PRD:** `docs/prd/PRD-watch-history-v2.md` · **ADR:** `docs/adr/0021-watch-history.md` (Accepted) · **Plan:** `docs/plans/plan-watch-history-v2.md` (Done)

- [x] **BE-1** `watch_history` migration, repository (upsert, trim, progress, page, summary), `WatchHistoryService` — `0a2a365`
- [x] **BE-2** `WatchHistoryController` (5 endpoints, rate limits) + hook in `VideoViewController.record` — `0a2a365`
- [x] **BE-3** Account deletion clears history — `0a2a365`
- [x] **FE-1** `api/watchHistory.js`, `keepalive`, `hooks/useWatchHistory.js` — `4c46791`
- [x] **FE-2** `VideoPlayer` progress + `startAt` resume via `AppShell.playVideo` — `4c46791`
- [x] **FE-3** History tabs + `WatchHistorySection` (search, pause, clear-all, day groups, paging) — `4c46791`
- [x] **FE-4** `WatchedBadge` on feed + Explore — `4c46791`
  - Follow-ups: `e7b8ed1` History in the mobile bottom nav; `3c00d84` icon-only nav; `d79d68f` settings menu in the bottom nav
- [x] **QA-1** Prod smoke, logged in — verified by owner 2026-10-18 (`14eeb7a`)

## Code health fixes (2026-10-18)

**Report:** `docs/reports/code-health-2026-10-18.md` — findings #1-#5

- [x] **CH-1** `loadUserByUsername` unknown user → `UsernameNotFoundException` (was NPE) — `40fe60b`
- [x] **CH-2** Comment delete: 404 / 403 via `CustomException` (was unmapped → 500) — `40fe60b`
- [x] **CH-3** Remove public debug `ThreadController` (`/thread/**`) — `40fe60b`
- [x] **CH-4** Guest comment tokens stored as SHA-256 + migration `202610180002` — `40fe60b`
- [x] **CH-5** webapp admin PATCH via shared `client.js` — `40fe60b`
- [x] **CH-6** Comments are login-only in the backend too (POST/DELETE need a JWT; guest token path removed)
- [ ] **QA-1** Prod after deploy: `./api/mock-test.sh`; logged-in comment create + delete works, anonymous POST gets 401

## Admin: account permissions (2026-10-18)

- [x] **AP-1** `permissions` in `AdminAccountDto` + `PATCH /admin/accounts/{id}/permissions` (rank rules as role change, revokes the target's JWTs)
- [x] **AP-2** Accounts tab "Permissions" column: one toggle chip per bit; `Mock-Test.http` checks the field
- [x] **AP-3** Role change sets `UserRole.defaultPermissions()` (ADMIN/SUPER_ADMIN 31, USER 0) and revokes the target's JWTs; migration `202610180003` backfills admins

## Feature: /autopilot skill (2026-10-19)

**Plan:** `docs/plans/plan-autopilot.md`

- [x] **AU-1** `.claude/skills/autopilot/SKILL.md` — stages, 2 gates, round caps 3; Skill-tool primary + worker fallback per stage — `f8fa31ce`
- [x] **AU-2** Verdict contract (`resources/verdict.md`) — blocking/advisory, parse rules — `d52f6b2e`
- [x] **AU-3** `scripts/qa-twice.sh` — run affected tests twice, pass/flaky/fail — `f8fa31ce`
- [x] **AU-4** Run ledger + `session.txt`/TASKS.md updates + run report in docs/reports — `d52f6b2e`
- [x] **AU-5** List `/autopilot` in CLAUDE.md, AGENTS.md pointer — `d52f6b2e`
- [x] **QA-1** First real run: suggestion re-review (not finding #6) — report `docs/reports/autopilot-2026-10-19-suggestion-rereview.md`

## Feature: Suggestion re-review (2026-10-19, autopilot)

**Plan:** `docs/plans/plan-suggestion-rereview.md`

- [x] **SR-BE-1** `rereview_count` migration + `reopen` / `requestRereview` service + DTO flags + i18n — `6c16388e`
- [x] **SR-BE-2** `POST /admin/video-suggestions/{id}/reopen`, `POST /suggestions/{id}/rereview` — `6c16388e`
- [x] **SR-FE-1** Admin Đề xuất tab: Reopen button (confirm) when `canReopen` — `29c1fd94`
- [x] **SR-FE-2** My suggestions: "Request re-review" on rejected cards (optional message, 2 max) — `29c1fd94`
- [x] **SR-QA-1** Owner prod check: reject → user re-review → approve; admin reopen — verified by owner 2026-10-19

## Refactor: suggestion status transitions (2026-10-19, autopilot)

**Plan:** `docs/plans/plan-suggestion-transitions.md`

- [x] **ST-1** `enums/SuggestionTransition` (+ `Refusal`) with table test — `08f16414`
- [x] **ST-2** `VideoSuggestionServiceImpl` uses it; existing tests unchanged and green — `08f16414`

## Feature: Headless autopilot (2026-10-19)

**Plan:** `docs/plans/plan-autopilot-headless.md` · **ADR:** `docs/adr/0022-headless-autopilot.md`

- [x] **AH-1** ADR-0022 (gates on GitHub, owner-only triggers, least privilege)
- [x] **AH-2** `.github/workflows/autopilot.yml` (plan / build jobs, 60 min, concurrency 1)
- [x] **AH-3** `SKILL.md` headless mode (untrusted input, denylist, draft PR / merge gates)
- [x] **AH-4** Guide vi/en headless section
- [x] **AH-5** Owner: `claude setup-token` → `gh secret set CLAUDE_CODE_OAUTH_TOKEN`; create label `autopilot` — done 2026-10-19
- [x] **AH-QA-1** Owner: first run on a tiny issue (label → draft PR → /approve → merge → CI green) — issue #26 → PR #27 `b0a2d7a1`; fixes `ad8931fe`, `19e68821`, `773212f8`

## Fix: Reopen button disabled while pending (2026-10-19, autopilot, issue #26)

**Plan:** `docs/plans/plan-reopen-button-disable.md`

- [x] **RB-1** Reopen row button `disabled` while its request is pending
- [x] **RB-2** Test: disabled + aria-busy while pending, one request on double click

## Fix: Max re-review count from the API (2026-10-19, autopilot, issue #28)

**Plan:** `docs/plans/plan-rereview-max-from-api.md`

- [x] **RM-1** BE `SuggestionDto.maxRereviews` from `SuggestionTransition.MAX_REREVIEWS` + service test
- [x] **RM-2** FE `SuggestionCard` uses `s.maxRereviews`, drop `REREVIEW_MAX` + test (`1/3` from API)

## Fix: Re-review modal closes on Escape and focuses the message field (2026-10-19, autopilot, issue #30)

**Plan:** `docs/plans/plan-rereview-modal-escape-focus.md`

- [x] **RE-1** `RereviewModal`: Escape closes (not while pending), textarea focused on open (c1d2a550)
- [x] **RE-2** Tests: Escape closes, Escape while pending keeps open, textarea has focus (c1d2a550)

## Feature: Admin suggestions mark re-review requests (2026-10-19, autopilot, issue #32)

**Plan:** `docs/plans/plan-admin-rereview-badge.md`

- [x] **RR-1** `AdminSuggestionTable` `StatusCell` shows a "Re-review n/max" badge when `rereviewCount > 0`; i18n key `sugg.rereviewBadge` (en + vi) fb67d234
- [x] **RR-2** Tests: badge with count/max (vi + en), no badge when 0 or missing fb67d234

## Feature: Dynamic cron job management (2026-10-19, autopilot)

**Plan:** `docs/plans/plan-dynamic-cron-jobs.md` · **ADR:** `docs/adr/0023-dynamic-cron-jobs.md`

- [x] **DJ-1** Liquibase `scheduled_job` table + 6 seed rows, entity + repository 985ba5b5
- [x] **DJ-2** `JobRegistry` + `DynamicJobScheduler` (TaskScheduler + CronTrigger, overlap guard); remove `@Scheduled` from AppScheduler jobs 985ba5b5
- [x] **DJ-3** Admin API `/admin/jobs` (GET, PATCH, POST runs) + validation + i18n errors + permission tests 985ba5b5
- [x] **DJ-4** FE api + React Query hooks for jobs e7b53b4f
- [x] **DJ-5** FE Admin "Scheduled jobs" tab (en + vi) + tests e7b53b4f
- [x] **DJ-6** Cron editor modal (crontab.guru-style) + cron tooltip; `cronstrue` (ADR-0024); BE `GET /admin/jobs/preview`

## Fix: Library back button style (2026-10-20, autopilot, issue #34)

**Plan:** in the PR body (lite mode)

- [x] **BACK-1** `.app-btn.back` in `index.css` (`background: var(--text); color: var(--bg)`)
- [x] **BACK-2** `LibraryView.jsx` lines 197, 221, 285 use `app-btn back`
- [x] **BACK-3** `LibraryView` test: back has `back`, Share keeps `secondary`

## Fix: Admin Video Vault title ellipsis on mobile (2026-10-20, autopilot, issue #38)

**Plan:** in the PR body (lite mode)

- [x] **TITLE-1** `index.css` (≤768px): `.admin-asset-title` one line, `max-width`, `text-overflow: ellipsis` 810cdb38
- [x] **TITLE-2** `AdminVideoTable.jsx:115` full title in `title` attribute 810cdb38
- [x] **TITLE-3** `AdminVideoTable` test: title span has the full title attribute 810cdb38

## Feature: Scheduled jobs report real failures (2026-10-20, autopilot lite)

- [x] **SJ-1** AppScheduler: 4 job bodies propagate failures so Admin shows FAILED (make-poem, sync-drive-videos, notification-digest, notification-retention) 62526c97

## Feature: In-App Report → GitHub issue (2026-10-20)

**Plan:** `docs/plans/plan-in-app-report.md` · **Spec:** `docs/specs/spec-in-app-report.md` · **ADR:** `docs/adr/0026-in-app-report.md`

- [x] **IR-1** Liquibase `app_report` + `AppReport` entity + `AppReportRepository` (cap count, paged list) + migration test ca21f28e
- [x] **IR-2** `AppProperties.Github` + `GitHubIssueClient`/`JdkGitHubIssueClient` (create, state) + `GitHubIssueStateCache`; stub-server tests, token never logged 9e16d0c5
- [x] **IR-3** `ReportService` (validation, labels, daily cap, body builder, store-then-call, retry, list + parallel state) + DTOs + `error.report.*` i18n; service tests 170354a4
- [x] **IR-4** `AdminReportController` (POST, GET paged, POST retry) + `@AuditLog`/`@RateLimited`; permission + contract tests c1c3760a
- [x] **IR-5** FE `api/reports.js` + hooks + `__APP_BUILD__` define + i18n `report.json`/`navReport`; tests 932991b1
- [x] **IR-6** FE `ReportPage` + AppShell nav above Settings (desktop + mobile); component tests d49f51fb
- [x] **IR-7** Owner: label `report`, PAT, `GITHUB_REPORT_TOKEN` in `/opt/funnyapp/.env`, prod check (issue #40 from prod; 500 fix 1cde69c8; token not in logs) — 2026-10-21

## Issue #42 — Report notice unreadable (autopilot, lite)

- [x] **FE-1** `.app-alert.info` rule in `index.css`
- [x] **FE-2** `ReportPage.jsx` notice `app-alert error` → `app-alert info`
- [x] **FE-3** Vitest: notice has class `info`, not `error`

## Issue #44 — Confirm dialog when granting ADMIN (autopilot, lite)

- [x] **FE-1** `AdminAccountTable`: promote to ADMIN opens a confirm dialog with the capability list
- [x] **FE-2** i18n `grantAdmin.*` in `en` and `vi` `admin.json`
- [x] **FE-3** Vitest: promote waits for Confirm, Cancel/Escape make no call, demote has no dialog

## Feature: Report issue state by GitHub webhook (2026-10-21)

**Plan:** `docs/plans/plan-report-webhook-state.md` · **Spec:** `docs/specs/spec-in-app-report.md` v1.3 · **ADR:** `docs/adr/0026-in-app-report.md` D7

- [x] **WH-1** Migration `github_state*` columns + `AppReport` fields + `GitHubIssueState` enum + repo conditional update 5582b2fc
- [x] **WH-2** `GitHubWebhookService` (HMAC verify, closed/reopened, ordering) + `GitHubWebhookController` + whitelist + `GITHUB_WEBHOOK_SECRET` 5582b2fc
- [x] **WH-3** List uses stored state; `ReportDto.githubStateReason` 5582b2fc
- [x] **WH-4** FE badge shows reason + i18n 90dd0a78
- [x] **WH-5** Owner: repo webhook + `GITHUB_WEBHOOK_SECRET` on VM + prod check (ping 204, #40 reopened/closed → APPLIED; no secret in logs) — 2026-10-21

## Issue #46 — History tab pills hard to see (autopilot, lite)

- [x] **FE-1** `.hist-pill` inactive: `--bg-card` fill + visible border (dark and light)
- [x] **FE-2** `.hist-pill.active`: `--bg-high` fill; light override teal border/icon
- [x] **FE-3** Existing tests + lint green; owner checks /history in both themes

## Feature: Notify the reporter when the report's issue is closed (2026-10-21)

**Plan:** `docs/plans/plan-report-closed-notify.md`

- [x] **RN-1** `REPORT_CLOSED` type + `ReportClosedEvent` from the webhook (APPLIED + CLOSED) + `ReportNotificationListener` (upsert, SSE) 801dcb9f
- [x] **RN-2** Digest email line `mail.digest.item.reportClosed` (en/vi) 801dcb9f
- [x] **RN-3** FE notification text + click opens Report page (en/vi) b3030e52

## Feature: Report page tabs (2026-10-21, autopilot lite)

- [x] **RT-1** `ReportPage` split into tabs "New report" (form + result) and "Recent reports" (list + paging + Retry); list fetched only on its tab; en/vi keys; tests 3d5232f8

## Feature: Notification dropdown tabs (2026-10-21, autopilot lite)

- [x] **NT-1** BE: admin category on `NotificationType`; optional `category` filter on `GET /notifications` c5ad0a54
- [x] **NT-2** FE: General / Admin tabs in the dropdown for admins, unread dot per tab, en/vi a7b4eb42

## Fix: Light-theme yellow admin badges (2026-10-21, autopilot lite, #48)

- [x] **FE-1** Light-theme override for `.admin-badge.pending/.missing_local/.missing_db/.size_mismatch` (#7a4d00, >=4.5:1) c3f9a9d7
- [x] **FE-2** `badgeContrast.test.js` computes WCAG contrast of the overrides c3f9a9d7

## Docs: Mermaid sequence diagrams for PRD features (2026-10-21)

- [x] **SQ-1** Rule + skills: sequence diagrams required for every feature with a PRD (`docs/sequence/`, `templates/artifacts/sequence.template.md`; CLAUDE.md, core-directives, scope, spec, swarm-plan) 36585edb
- [x] **SQ-2** Backfill diagrams for the 11 active PRDs + `docs/sequence/index.md`, mkdocs nav, tracking Sequence column 36585edb

## Tooling: Agent quality metrics (2026-10-21)

- [x] **AM-1** `/autopilot` records every run: `Autopilot-Run: <id>` commit trailer + `docs/metrics/agent-runs/<id>.json` (`resources/run-metrics.template.json`) b8e6f917
- [x] **AM-2** `scripts/agent-metrics.mjs` (escaped defects, reverts, rounds, CI, PR lead time, cost) + node tests; baseline `docs/reports/agent-metrics-2026-10.md` b8e6f917

## Feature: Agent self-improvement loop "Evolve" (2026-10-21, ADR-0027)

**Plan:** `docs/plans/plan-agent-evolve.md`

- [x] **EV-1** `agent-metrics.mjs --json` signals with stable ids bda91628
- [x] **EV-2** `scripts/evolve.mjs` (signals, check-paths, manifest, eval, gate) + tests bda91628, 426a1b9c
- [x] **EV-3** First seeded case from `62526c97` + `evals/README.md` fe36685d, 426a1b9c
- [x] **EV-4** `/evolve` skill + first evolution (reviewer rule; case caught 0/3 → 3/3) fe36685d, 426a1b9c
- [x] **EV-5** `.github/workflows/agent-evolve.yml` (propose + ship jobs) 426a1b9c; removed 2026-10-21 by the owner (headless cannot edit `.claude/`), `/evolve` is local only

## Headless Evolve with staged proposals (2026-10-22, ADR-0029)

- [x] **EH-1** ADR-0029: agent stages file copies under `evolve-out/`, ship job applies them
- [x] **EH-2** `evolve.mjs manifest` (one row per signal, `none` closes) + `apply` (git plumbing, allowlist) + tests
- [x] **EH-3** `.github/workflows/agent-evolve.yml` restored on the staging design
- [x] **EH-4** `/evolve` Headless Mode section, mirror, guides EN/VI, ADR-0027 D4, tracking
- [x] **EH-5** First `workflow_dispatch` run 39777667911: agent wrote `evolve-out/` with no prompt, apply built the branch, check-paths rejected a compress proposal that edited protected lines (#55)

## Evolve signal from in-app bug reports (2026-10-22, ADR-0027 amended)

- [x] **BG-1** `agent-metrics.mjs`: `bug:#N` signal, closed `bug` issue → fix commit → `git blame` of the changed lines → agent run; summary + report section
- [x] **BG-2** Tests: `changedOldRanges`, `fixCommitsFor`, `linkBugs` + signal/summary
- [x] **BG-3** `/evolve` skill + mirror, ADR-0027, guides EN/VI
- [x] **BG-4** Link to Claude-co-authored session commits when no run wrote the lines (`origin: session`); today 4 of 5 bug reports become signals (#42, #51, #53, #56)

## Report table loading indicator (#51, autopilot lite)

- [x] **FIX-1** Loading row + `vid-spinner--sm` + `list.loading` (en, vi) on the Recent reports table
- [x] **FIX-2** Tests: loading vs empty, page change keeps rows under the loading row

## Import schedule input layout shift (#53, autopilot lite)

- [x] **FIX-1** Always render the schedule input in `ImportForm` (disabled + `import-schedule-idle` in NOW mode) and add `.import-schedule` CSS
- [x] **FIX-2** Test: input present+disabled in NOW, enabled after switching to LATER, disabled again on switch back

## Stored video owner shown as @unknown (#56, autopilot lite)

- [x] **FIX-1** `Converter.toVideoDto`: `DEFAULT_OWNER = "funnyapp"` instead of the `"unknown"` literal
- [x] **FIX-2** Tests: `StreamVideoServiceImplTest` expects `funnyapp`; new `ConverterTest.toVideoDto` case (fails without the fix)

## Video action bar icon-only (autopilot lite)

- [x] **IC-1** `VideoSwiper` action bar: drop word labels (Comment, Save, Share, Delete), keep `title` tooltip, add `aria-label` + `aria-hidden` icons (nav arrows too)
- [x] **IC-2** `VoteButtons`: drop the Dislike label, keep the Like count; `aria-label` (Like includes the count)
- [x] **IC-3** Tests: `VideoSwiper.actions.test.jsx`, VoteButtons icon-only case (both failed before the change)

## Admin delete video with local + Drive cleanup (#58, autopilot lite)

- [x] **DEL-1** (PR #59) `VideoStorageService.deleteDriveFile` (404 = gone, other failure -> error) + sourceId guard `[A-Za-z0-9_-]+` for the local path and the Drive call
- [x] **DEL-2** (PR #59) `AdminVideoService.deleteVideo(id, deleteLocal, deleteDrive)`, `DELETE /admin/videos/{id}?deleteLocalFile&deleteDriveFile` (default false), `@AuditLog`; Drive first, then local, then row
- [x] **DEL-3** (PR #59) Webapp: dialog checkboxes in `AdminVideoTable`, `deleteVideo(id, opts)`, en + vi strings, tests

## Report screen dropdown (#60, autopilot lite)

- [x] **RS-1** (PR #61) `ReportPage` optional screen select; page sent is the pick, else `fromPage`; reset only when not FAILED
- [x] **RS-2** (PR #61) en + vi `screenLabel` / `screen.*` strings
- [x] **RS-3** (PR #61) Tests: default, override, reset after success, FAILED keeps choice

## Backend version on in-app reports (2026-10-23, lite)

- [x] **RV-1** Image carries `APP_VERSION=prod-<N>` (Dockerfile `ARG`/`ENV`, CI `build-args`); `app.version: ${APP_VERSION:dev}`
- [x] **RV-2** `app_report.api_version` (Liquibase `202610230001`), stamped by the server in `ReportServiceImpl` (never from the client); issue body adds `- API: <version>`; tests
- [x] **RV-3** (2026-11-06) Fix: prod reports showed `dev` because prod runs the JAR on the VM, not the image. `app.version` is now baked into the JAR (`@app.build.version@` resource filtering, CI `-Dapp.build.version=prod-N`); the build job computes N once, the docker job reuses it
- [x] **RV-4** (2026-11-06) `app.version` is `prod-<7-char commit sha>` (matches the FE build id) instead of `prod-N`; N stays for the Docker/Helm/git tags

## Report screen dropdown: missing screens (#62, autopilot lite)

- [x] **RS2-1** `ReportPage`: add `report`, `settings` and `other` to the screen select; `other` sends page `null` (never `'other'`)
- [x] **RS2-2** en + vi `screen.report` / `screen.settings` / `screen.other` strings
- [x] **RS2-3** Tests: `report` posts 'report'; `other` posts null despite `fromPage`; reset to blank after success

## Settings toggle off state visibility (#64)
- [x] **FE-1** `.settings-toggle` off: `--bg-high` track, `--text-muted` ring + knob; `.on` unchanged
- [x] **FE-2** `settingsToggleContrast.test.js` (fails on old CSS, passes now)

## Feature: Contributor role + autopilot permissions (2026-10-23, ADR-0030, [plan](docs/plans/plan-contributor-autopilot-permissions.md))

- [x] **CA-1** BE: `UserRole.CONTRIBUTOR`, `Permission.AUTOPILOT_*` (32/64, `ALL_BITS` stays 31), `/admin/reports/**` matcher before `/admin/**`, report controller `hasRole('CONTRIBUTOR')` without `@HasPermission`; real-filter-chain test e1eeb892
- [x] **CA-2** BE: `AdminAccountServiceImpl` autopilot bits SA-only, not on USER, kept/cleared on role change (BR-3/5/6/7) (after CA-1) 8ff49500
- [x] **CA-3** BE: report label by bits (BR-8/9), retry downgrade (BR-10), shared cap ADMIN+CONTRIBUTOR + index changeset, "a CONTRIBUTOR" body (after CA-1) 59a64873 9f82a9c5
- [x] **CA-4** FE: `canReport`, `allowedAutoLabels`, AuthContext keeps `permissions`, Report nav + REPORT_CLOSED for CONTRIBUTOR bd0298b5
- [x] **CA-5** FE: report form autopilot options by bits, en/vi (after CA-4) 9e96b891
- [x] **CA-6** FE: account table CONTRIBUTOR rank/badge/role select + SA-only autopilot toggles, en/vi (after CA-4) e340ce6c 102fced0

## Feature: HLS streaming for selected videos (2026-10-24, ADR-0031, [plan](docs/plans/plan-hls-streaming.md))

- [x] **HL-1** BE: `video_sources.hls_status/hls_error` changeset, `HlsStatus`/`HlsErrorCode`, atomic `claimNextHls`, `app.hls.*` config, flag constant 5c485b5f
- [x] **HL-2** BE: `HlsStorage` (paths, validation, tmp→publish, delete, sweep) + `FfmpegHlsClient` (ffprobe codec check, ffmpeg stream copy, timeout kill) 36cb446f
- [x] **HL-3** BE: `HlsTranscodeWorker` single job, lock → claim → probe → disk guard → segment → publish guard, startup recovery + orphan sweep (after HL-1, HL-2) 7ad4750d e61f747e 64d66721
- [x] **HL-4** BE: SUPER_ADMIN PUT/DELETE `/admin/videos/{id}/hls` + audit, admin DTO, delete cleanup, re-download hook (after HL-3) 61e7b83a
- [x] **HL-5** BE: public playlist/segment endpoints, `hlsUrl` in DTOs with flag read once per request (after HL-1, HL-2) cbc6b067
- [x] **HL-6** FE: `hls.js@1.7.3`, `useHlsSource` with Range fallback in `VideoPlayer`, swiper preload rule 23b6066c 1e436475
- [x] **HL-7** FE: admin HLS column, SA toggle, auto refetch, en/vi (after HL-4) 74a24c48 1e436475

## Lite: yt-dlp H.264 import format (2026-10-24, autopilot lite, no plan file)

- [x] **YT-1** BE: yt-dlp FORMAT `hd/sd/bv*[vcodec^=avc1]+ba[ext=m4a]/...` + `-S res:720` (Facebook progressive H.264, YouTube avc1, ~720p by the smaller side) 7648747e
- [x] **HC-1** BE: WARN log `video=[..] audio=[..]` when HLS refuses a source with UNSUPPORTED_CODEC 53e9268b

## Lite: BE streaming perf (2026-10-24, autopilot lite, from /swarm-review perf)

- [x] **ST-1** BE: every Range form capped at 1 MB, missing header = `bytes=0-`, invalid/unsatisfiable = 416 `bytes */size` 69ccd719
- [x] **ST-2** BE: cache misses streamed from disk (opened inside the response body), bounded `accessCounter`, chunk cache weighed at 32 MB 04de01d2 ed14e981

## Lite: BE perf High items (2026-10-24, autopilot lite, from /swarm-review perf)

- [x] **PH-1** BE: `show-sql`/`format_sql` only in the dev profile 74478a77
- [x] **PH-2** BE: audit logging reuses the static mapper, List results logged by size only, no `@AuditLog` on the public feed fc5acab1
- [x] **PH-3** BE: rate limiter keyed per endpoint, bounded Guava cache, single-flight window (reactions 30 → 60/min) f9ef2dc7
- [x] **PH-4** BE: thumbnail ffmpeg output discarded, 60 s timeout + kill, one run at a time eb068c89
- [x] **PH-5** BE: Drive client connect 10 s / read 60 s timeouts 7520d0c8

## Fix: BE performance Medium items (2026-10-24, [plan](docs/plans/plan-be-perf-medium.md))

- [x] **PM-1** BE: JWT SecretKey + JwtParser built once 9a02f760
- [x] **PM-2** BE: permission enforcement flag cached 15 s, per-check logs to DEBUG 61a149c5 441daa10
- [x] **PM-3** BE: feed list cache (30 s, evicted on video mutations) + partial feed index 3f695b72
- [x] **PM-4** BE: explicit Hikari pool size and 5 s connection timeout 7d6e2e5d
- [x] **PM-5** BE: `existsByParentId` for comment delete ddda7c45
- [x] **PM-6** BE: incognito cache per user + trimToCap only on a new history row a17bd405
- [x] **PM-7** BE: Range hot-path logs to DEBUG 33bc2d39

## Feature: Basic PWA (2026-10-24, [plan](docs/plans/plan-pwa-basic.md))

- [x] **PW-1** FE: service worker (navigation shell + hashed assets only), build-id `version.json`, registration in production a6dfd4b3 ae83a137
- [x] **PW-2** FE: new-version banner (polls `version.json`), installable manifest + iOS meta, en/vi 32839c3c

## Lite: Library Create button colour (2026-10-24, autopilot lite --auto)

- [x] **LB-1** FE: Create collection uses a new `app-btn outline` style so it no longer matches the filled Play button c614449f

## Lite: Settings build number (2026-10-24, autopilot lite --auto)

- [x] **SB-1** FE: build number ("Phiên bản <sha7>") at the bottom of Settings d600cb1f

## Lite: Hide prev/next arrows on touch screens (2026-10-24, autopilot lite, issue #66)

- [x] **NA-1** FE: hide `.nav-arrows` under `@media (pointer: coarse)` + CSS source test

## Lite: Square video player corners on mobile (2026-10-27, autopilot lite, issue #68)

- [x] **FE-1** FE: `.video-player` class + mobile `border-radius: 0 !important` (the inline radius 16 beat the card rule)
- [x] **FE-2** FE: Vitest check that the player root has `video-player`

## Lite: Desktop Home reel runs up behind the header (2026-10-27)

- [x] **RH-1** FE: Home header transparent + main full 100vh, card `maxHeight` 100vh-40; header icons get a backdrop, mute moves top-left on desktop Home
- [x] **RH-2** FE: Vitest `AppShell.overlay.test.jsx` (Home overlay vs solid header on other tabs)

## Lite: Reel-style time on the video player (2026-10-28, autopilot lite, issue #70)

- [x] **VT-1** FE: `m:ss / m:ss` label under the category in the scrim in `VideoPlayer` (reuses `formatClock`)
- [x] **VT-2** FE: Vitest for the time label (shown, updated, hidden for NaN/Infinity, reset on video change)

## Lite: Player progress bar visible in light theme (2026-10-28, autopilot lite, issue #72)

- [x] **PB-1** FE: `player-progress-track/fill` classes (fixed bright fill; light-theme override) replace the inline styles in `VideoPlayer` c64e5f31
- [x] **PB-2** FE: Vitest for the fill class + width (extend `VideoPlayer.progress.test.jsx`) c64e5f31

## Feature: Spring Boot 4.1 upgrade (2026-10-28, ADR-0033, [plan](docs/plans/plan-spring-boot-4-upgrade.md))

- [x] **SB4-1** BE test: JSON contract baseline on 3.5 (`JsonContractTest` + 31 fixtures in `json-contract/`, `ErrorJsonContractTest`, `NotificationPayloadContractTest`, `JsonReadContractTest`, legacy JWT fixtures; autopilot lite) 08e8127f
- [x] **SB4-2** BE: jjwt 0.13.0 + `jjwt-orgjson`; drop unused hypersistence + jackson-dataformat-yaml (on 3.5) 02fe8707
- [x] **SB4-3** folded into SB4-4 (fallback triggers 2+3: Jackson 3.1.7 needs jackson-annotations 2.21, Boot 3.5.0 pins 2.19.0 → `NoClassDefFoundError: JsonSerializeAs`; nothing committed)
- [x] **SB4-4** BE: Boot 4.1.2 bump + MVC-side Jackson 3 + Security 7 / Hibernate 7 / test-slice fixes + tech-strategy, CLAUDE.md (incl. folded SB4-3) 6f42137d
- [x] **SB4-5** Ops: deploy, prod smoke test, 7-day watch (deployed 2026-10-28; mock-test 22/22; prod log: Liquibase 0 pending, no migrator renames → migrator removed; owner smoke pass 2026-10-29 (old session, password + MFA, Range stream, SSE, CORS PATCH/PUT); 7-day watch closed early by owner 2026-10-29)

## Feature: Frontend dependency upgrade (2026-10-29, ADR-0034, [plan](docs/plans/plan-frontend-deps-upgrade.md))

- [x] **FD-1** FE: in-range bumps (React 19.3, Router 7.18, TanStack 5.105, i18next, Testing Library, cronstrue) + hls.js exact 1.7.4 82be7105
- [x] **FD-2** FE: remove the 4 unused `@fortawesome/*` packages 82be7105
- [x] **FD-3** FE: Vite 8 + plugin-react 6 + Vitest 5 + jsdom 29 + jest-dom 7 (check `version.json`, lazy `hls` chunk, main chunk ≤ 258.8 kB gzip) 82be7105
- [x] **FD-4** FE: ESLint 10 + react-hooks 7 + react-refresh 0.5 + globals 17 (spec Rule 6 threshold) 82be7105
- [x] **FD-5** CI/docs: Node 22 in deploy-web + autopilot; tech-strategy (×2) Vite 8 / hls.js 1.7.4; README 82be7105
- [x] **FD-6** Land: one commit 82be7105 (autopilot [report](docs/reports/autopilot-2026-10-29-frontend-deps-upgrade.md)); Deploy Frontend green on Node 22.23.4, owner prod smoke pass 2026-10-29
- [x] **FD-F1** Follow-up (spec Rule 6): fix `react-hooks/set-state-in-effect` (10 warnings) and set the rule back to error in `webapp/eslint.config.js` 6ed44dde
- [x] **FD-F2** Follow-up (spec Rule 6): fix `react-hooks/refs` (8 warnings) and set the rule back to error 6ed44dde
- [x] **FD-F3** Follow-up (spec Rule 6): fix `react-hooks/immutability` (2 warnings) and set the rule back to error 6ed44dde
- [x] **FD-F4** Fix: admin comment selection cleared 300 ms after mount by the search debounce (flaky `bulk remove` test), regression test d212e176

## Lite: Sequence diagrams synced with code (2026-10-30, swarm-review)

- [x] **SQ-1** Review all 15 `docs/sequence/` files against code (5 parallel reviewers): 3 High in in-app-report (CONTRIBUTOR role, cap roles, autoLabel permission bit), index missing 2 rows
- [x] **SQ-2** Fix drift in 14 sequence docs + index.md (caches FeedCache/IncognitoCache, missing error branches, CI deploy flows, Status Done on the two upgrade docs)

## Feature: Collection-only videos (2026-10-30, ADR-0035, [plan](docs/plans/plan-collection-only-videos.md))

- [x] **CO-1** BE: `visibility` enum replaces `is_hide` (formatted SQL changeset + rollback, entity, every reader, legacy admin API kept) + local migration run on a prod-like dump 02376098
- [x] **CO-2** BE: `PATCH /admin/videos/{id}/visibility` takes `{visibility}` (legacy `{hidden}` still accepted) 02376098
- [x] **CO-3** BE: import `visibility` (4104 `INVALID_VISIBILITY`), copied onto `video_sources` by `saveInfo` / `upsertInfo` via `drive_file_id` 02376098
- [x] **CO-4** FE: admin three-state visibility control, collection-only badge, Add to collection row action 488e285f
- [x] **CO-5** FE: Import form "Collection only" option + import table badge 488e285f
- [x] **CO-6** FE: deep-link fallback inserts a non-feed video at slide 0 488e285f
- [x] **CO-7** Land: prod backup, push 1 (CO-1..CO-3), push 2 (CO-4..CO-6), prod smoke, diagrams As-built (owner smoke passed 2026-10-31)
- [x] **CO-F1** Follow-up: remove legacy `{hidden}` body and `hidden` DTO field 352b428a

## Feature: Admin bulk actions (2026-11-01, ADR-0036, [plan](docs/plans/plan-admin-bulk-actions.md))

- [x] **BK-1** BE: shared `BulkResultDto` + `POST /admin/videos/bulk` (STATUS, VISIBILITY, DELETE local-only) 757ace7a
- [x] **BK-2** FE: `useBulkSelection` + `BulkActionBar` + `formatBulkResult`; Comments refactored onto them (no behavior change) 0e2a03da
- [x] **BK-3** FE: Video Vault / Flagged bulk status, visibility, delete 5a3a72ed
- [x] **BK-4** BE: `POST /collections/{id}/videos/bulk` 7dc33cdb
- [x] **BK-5** FE: bulk add to collection (pick-one modal) a31ab437
- [x] **BK-6** BE: `POST /admin/accounts/bulk` (ROLE, GRANT/REVOKE_PERMISSION, DELETE) 978b8a9b
- [x] **BK-7** FE: accounts bulk bar fd910c54
- [x] **BK-8** BE: `POST /admin/video-suggestions/bulk` (APPROVE, REJECT) 9d4f282b
- [x] **BK-9** FE: suggestions bulk bar ed1edae8
- [x] **BK-10** BE: `POST /admin/video-imports/bulk` (CANCEL, RETRY) f56f4443
- [x] **BK-11** FE: imports bulk bar 5dcd872d
- [x] **BK-F1** Review follow-ups: wave-1 fixes 7664769f; collector not-found mapping 2f2e38bf; shared bulk notice e7b228a7; import cancel count, no duplicate collection, busy permission controls d489d42b
- [x] **BK-12** Land: pushed 53e3f9a7, CI green (prod-119), owner prod smoke per tab passed 2026-11-02, diagrams As-built

## Fix: row ⋮ menu hidden under the table (#78, PR #79, lite)

- [x] **FIX-1** RowActionsMenu popover portaled to `document.body`; outside-click ignores the popover
- [x] **FIX-2** `.row-menu-popover` z-index 60 (above mobile nav menu)
- [x] **FIX-3** Regression test in RowActionsMenu.test.jsx

## Lite: Autopilot column in Recent reports (#80, PR #81)

- [x] **AP-1** ReportPage.jsx Autopilot column (CREATED: applied label from `labels`; FAILED: requested `autoLabel`), colSpan 8
- [x] **AP-2** `list.colAutopilot` in en/vi report.json
- [x] **AP-3** Tests in ReportPage.test.jsx (5 cases + colSpan)

## Lite: Hide username in header after login (#82, PR #83)

- [x] **HU-1** AppShell.jsx: removed the logged-in username span from the header
- [x] **HU-2** AppShell.header.test.jsx (fails without HU-1, proved by stash)

## Lite: SUPER_ADMIN 403 on permission-gated admin endpoints (#84)

- [x] **FIX-1** JWTAuthenticationFilter: SUPER_ADMIN gets Permission.ALL_BITS ORed into details permissions
- [x] **FIX-2** Filter tests (SA/0, SA/64, ADMIN/0, USER/0); SA/0 fails without FIX-1 (stash proof)
- [x] **FIX-3** TASKS.md hashes + run metrics JSON

## Lite: Edit video title and description in admin Vault tab (#86)

Plan: docs/plans/plan-video-edit-details.md · Run: 2026-11-06-video-edit-details

- [x] **ED-1** AdminVideoService.updateDetails + PATCH /admin/videos/{id}/details (validation, audit, feed cache)
- [x] **ED-2** AdminVideoDto.description
- [x] **ED-3** api/admin.js + useUpdateVideoDetails hook
- [x] **ED-4** VideoEditModal + Edit row action + en/vi i18n
- [x] **ED-5** Tests (service, controller, permission, modal, table) + run metrics JSON

## Refactor: Split AdminController by admin area (report 2026-11-07, finding 3)

Plan: docs/plans/plan-admin-controller-split.md

- [x] **AC-1** AdminRouteContractTest: the 19 admin routes + security expressions, written before the split — 7c30894e
- [x] **AC-2** AdminCommentController (4 endpoints) + tests moved — 41906488
- [x] **AC-3** AdminAccountController (5 endpoints) + tests moved — 0fbd3d0e
- [x] **AC-4** AdminVideoController (10 endpoints incl. /stats), delete AdminController — 0db76628
- [x] **AC-5** Permission test wiring across the three controllers (done inside AC-2..AC-4) — in 41906488..0db76628
- [x] **AC-6** mvn verify, local boot check, jdeps fan-out ≤ 22 each, update report — fan-out 16/14/13, verify 96.52%; boot check left to deploy smoke

## Review: Backend system health (swarm-research, 2026-11-08)

Report: docs/reports/system-health-2026-11-08.md

- [x] **R-1** 6 parallel reviewers (security, concurrency, data, arch, integrations, tests/ops) + orchestrator spot-verification
- [x] **R-2** Synthesis report, score 7.0/10, 1 Critical (MFA IDOR) + 9 High
- [~] **R-3** Fix batches: security P1 (MFA IDOR, landed), P2 (MFA brute force, landed), P3 (skipped by owner), P4 (share-link IDOR, landed), P5, resilience, data/infra P7–P9, CI/ops P10 (pending user decision)

## Lite: Fix MFA IDOR (system-health 2026-11-08, P1)

- [x] **MF-1** setupMfa/enableMfa/disableMfa bind to the JWT user; enable rejects when already enabled; otpauth label URL-encoded — 4fc275b9
- [x] **MF-2** username removed from EnableRequest/DisableRequest and /mfa/setup query — 4fc275b9
- [x] **MF-3** webapp auth.js + ProfileModal stop sending username — 4fc275b9
- [x] **MF-4** MFA tests rewritten on the security context + regression tests (foreign user, already enabled, no JWT) — 4fc275b9

## Lite: Fix MFA OTP brute force (system-health 2026-11-08, P2)

- [x] **MB-1** MFASessionStore failed-attempt counter (atomic, same TTL), cleared on remove — 3c63344c
- [x] **MB-2** verifyMfa: 5th wrong OTP kills the session (error.mfa.tooManyAttempts), success removes the token — 3c63344c
- [x] **MB-3** @RateLimited on /mfa/verify, setup, enable, disable — 3c63344c
- [x] **MB-4** Regression tests (store, service, controller annotations) — 3c63344c
- [x] **MB-5** RateLimitAspect: AnonymousAuthenticationToken keyed by IP, not a global USER:anonymousUser bucket — 3c63344c

## Lite: Fix share-link delete IDOR (system-health 2026-11-08, P4)

- [x] **SL-1** deleteShareLink: only the link's owner (JWT user id) can delete; missing or foreign link → 404 error.share.notFound, no JWT → 401 — d7f920bc
- [x] **SL-2** Regression tests (owner deletes, foreign user 404 no delete, missing 404, no auth 401) — d7f920bc

## Feature: Admin video size (2026-11-11, [plan](docs/plans/plan-admin-video-size.md))

- [x] **VS-1** Liquibase `file_size BIGINT NULL` on video_sources + `VideoSource.fileSize` — 00a7317b, aae06213
- [x] **VS-2** Write size at ingest (saveInfo, upsertDriveSource with COALESCE) — blocked by VS-1 — 00a7317b, aae06213
- [x] **VS-3** `VideoFileSizeBackfill` startup listener (null Drive rows from `.full`) — blocked by VS-1 — 00a7317b, aae06213
- [x] **VS-4** `AdminVideoDto.fileSize` + mapping in GET /admin/videos — blocked by VS-1 — 00a7317b, aae06213
- [x] **VS-5** FE shared `utils/formatBytes.js`; DriveSyncPanel uses it — 715b4fe6
- [x] **VS-6** FE Size column in AdminVideoTable + en/vi `colSize` — blocked by VS-4, VS-5 — 072bac98
- [x] **VS-7** Total Size stat card: `AdminStatsDto.totalFileSize` (JPQL `coalesce(sum)`) + FE card en/vi `statTotalSize` — 9c0d7374, 35ad5de3
- [x] **VS-8** Fix: Video Vault Size/Metrics hidden under sticky Actions at ~1536px (table-scoped CSS) — 63c26dce
- [x] **VS-9** Fix: 6 stat cards wrap at ~1536px → minmax(160px) — ed657bea

## Feature: SePay payments — donations + Premium (2026-11-12, [plan](docs/plans/plan-sepay-payments.md), [ADR-0037](docs/adr/0037-sepay-bank-transfer-payments.md))
- [x] **PAY-1** Liquibase premium_plans/payment_orders/sepay_transactions + users.premium_until; entities, enums, repos — 87861d89, cdb20cb0, 042610d9
- [x] **PAY-2** AppProperties.Sepay, order create/get, VietQR URL, PaymentController, expiry job — blocked by PAY-1 — 0ad76991
- [x] **PAY-3** SePay webhook: HMAC verify, dedupe, matching + amount rules, premium extension — blocked by PAY-2 — 26e5ef73
- [x] **PAY-4** Admin notifications DONATION_RECEIVED / PREMIUM_PURCHASED / PAYMENT_UNDERPAID — blocked by PAY-3 — c9b5f2e1
- [x] **PAY-5** Reconciliation job on SePay API v2 searched by code prefix; UUID → negative sepay_id, dedupe by bank reference + amount; Harness flag sepay_reconcile_enabled (replaces SEPAY_RECONCILE_ENABLED)
- [x] **PAY-6** Admin payments API: orders, unmatched, totals, link, resolve, plans CRUD — b4a40137
- [x] **PAY-7** User premium/premiumUntil in DTO + Settings section + badge — blocked by PAY-1 — a0186dce, 2e4f8e6c
- [x] **PAY-8** FE Donate page (nav, QR, polling, thank-you, Premium tab) — blocked by PAY-2 — e1f41948
- [x] **PAY-9** FE admin DONATIONS tab — blocked by PAY-6 — bc7c0add, b3f60fb2
- [x] **PAY-SEC** Security review fixes: proxy-aware client IP, order lookup rate limit + format check, purge unpaid expired orders, amount exactness, case-insensitive hex, hoisted pattern — 0e20146f
- [x] **PAY-11** Admin order row menu: mark paid (manual, amount rules) / cancel; date + time in payment tables — 6a18df88
- [x] **PAY-12** Admin "Ignore" action for unmatched transfers (UNMATCHED → IGNORED, kept in DB); webhook verified end-to-end in SePay Test mode
- [x] **PAY-13** Admin "Check on SePay" per order (API v2 q=<order code>); reconcile job no longer filters by account (sandbox)
- [ ] **PAY-10** Ops: SePay dashboard + secrets, sandbox simulate, prod smoke, ADR Accepted — blocked by PAY-4, PAY-5, PAY-7, PAY-8, PAY-9

## Feature: Payment provider abstraction (2026-11-15, [plan](docs/plans/plan-payment-provider-abstraction.md), [ADR-0038](docs/adr/0038-payment-provider-abstraction.md))
- [x] **PP-1** Neutral model + `PaymentProvider` port + registry; extract `PaymentIngestionService` — d5fad2e2 (PP-1..PP-5 in one commit)
- [x] **PP-2** SePay adapter package; neutral reconcile service; `/webhooks/payments/{provider}` + `/webhooks/sepay` alias — blocked by PP-1
- [x] **PP-3** Config split `app.payment.*` / `app.payment.sepay.*` with `SEPAY_*` fallbacks — blocked by PP-2
- [x] **PP-4** Migration `payment_transactions` (provider, provider_tx_id), `payment_orders.provider`, job `reconcile-payments` — blocked by PP-3
- [x] **PP-5** Admin API + FE neutral naming (`id`, check-provider, i18n) — blocked by PP-4
- [x] **PP-6** Docs: ADR Accepted, runbook "add a provider", tracking — blocked by PP-5

## Fix: money input auto-format (2026-11-17, issue #93, PR #94, lite)
- [x] **MI-1** `MoneyInput` + `utils/moneyInput.js` (vi-VN grouping, digits-only onChange, 12-digit cap)
- [x] **MI-2** DonatePage custom amount uses `MoneyInput`
- [x] **MI-3** AdminPaymentsTab mark-paid popup uses `MoneyInput`
- [x] **MI-4** Tests: helper, component, Donate, AdminPayments

## Feature: DB backup to Google Drive (2026-11-17, [plan](docs/plans/plan-db-backup-google-drive.md), [ADR-0039](docs/adr/0039-db-backup-google-drive.md), [spec](docs/specs/spec-db-backup-google-drive.md))
- [x] **DB-1** Refactor: `ProcessFactory.start(cmd, extraEnv)` overload; extract `OAuthDriveClientFactory` (video import unchanged) — 12ee2f1e
- [x] **DB-2** `AppProperties.Backup` + yaml + `.env.example`; `BackupTier`, `BackupErrorCode`, `BackupException`, `BackupRedactor`, `JdbcUrl` — 3e92a8f3 (`.env.example` left to the owner: deny rule)
- [x] **DB-3** `PgDumpRunner` (argv, PGPASSWORD env, timeout kill, stderr redaction, PGDMP check) — blocked by DB-1, DB-2 — 2a2e8099, 41429c81 (600 before dump)
- [x] **DB-4** `BackupStore` + `DriveBackupStore` (tier subfolders daily/weekly/monthly auto-created, upload with appProperties, list by tier, trash, error mapping) — blocked by DB-1, DB-2 — 63d92d77
- [x] **DB-5** `DbBackupServiceImpl` (shared lock, steps, retention, prune warning) + `BackupAlertNotifier` + metrics — blocked by DB-3, DB-4 — 543a9363
- [x] **DB-6** `JobRegistry`/`AppScheduler` wiring + migration `202611170001-db-backup-jobs.sql` + migration test; boots locally — blocked by DB-5 — d3ed35be (boot check deferred to DB-8 by owner)
- [x] **DB-7** Restore runbook, mkdocs nav, tracking — blocked by DB-6 — d40c34e2
- [x] **DB-8** Prod rollout: env, Run now ×3, failure drill, restore drill, ADR-0039 Accepted — blocked by DB-7 — deployed 820aa201, prod OK 2026-11-17; restore + failure drills pending (quarterly)

## Feature: Job run history (2026-11-18, [plan](docs/plans/plan-job-run-history.md))
- [x] **JR-1** Migration `202611180001-job-run.sql`, `JobRun` entity, `JobRunResult`/`JobTrigger`, `JobRunRepository` + migration test
- [x] **JR-2** `JobRunService` (record + keep 100 per job, masked one-line error, latest per job in one query, recent) + tests
- [x] **JR-3** `DynamicJobScheduler` records SCHEDULE/MANUAL runs incl. SKIPPED (best effort), in-memory `lastRuns` removed; `GET /admin/jobs/{name}/runs` (ADMIN)
- [x] **JR-4** Admin → Jobs: expandable history (20 latest), en/vi, success/skipped badges, tests
- [x] **JR-5** mvn verify + vitest + build green; deployed 325e865c (+ modal d81ff63b, cron nowrap d583cc22); prod records runs OK 2026-11-18

## Fix: duplicate payment for one transfer code (2026-11-18, issue #95, PR #96, lite)
- [x] **DUP-1** Re-check the reference dedupe after the order row lock, before the MATCHED store (early check stays)
- [x] **DUP-2** Blank-reference fallback key: same order, amount, timestamp under another id (`existsSameTransferForOrderUnderOtherId`)
- [x] **DUP-3** Tests in `PaymentIngestionServiceImplTest`; the DUP-1 InOrder test and the DUP-2 test fail without the fix

## Feature: Maven → Gradle build (2026-11-23, [plan](docs/plans/plan-gradle-migration.md), [ADR-0040](docs/adr/0040-gradle-build.md))
- [ ] **GR-0** Owner accepts ADR-0040 (Kotlin DSL, Gradle 9.x wrapper, single coverage gate from `.coverage-threshold`)
- [ ] **GR-1** Gradle next to the pom (wrapper, `build.gradle.kts`, preview, lombok, `@app.build.version@` filtering, JaCoCo gate, same JAR name) + `BuildVersionFilteringTest`; parity with Maven proven (deps, test count, LINE %, JAR boots) — blocked by GR-0
- [ ] **GR-2** Local scripts (`startLocal`, `unittest`, `qa-twice`, `claude-autopilot-merge`) use `./gradlew` — blocked by GR-1
- [ ] **GR-3** CI (`funnyapp-ci.yml`, `autopilot.yml`), Dockerfile, Sonar, aic path on Gradle; push after approval; prod shows `prod-<sha>` — blocked by GR-1
- [ ] **GR-4** Delete `pom.xml`; update tech-strategy, CLAUDE.md, AGENTS.md, README, autopilot skill, templates, living docs; ADR-0040 Accepted — blocked by GR-2, GR-3

## Feature: Path-based URLs (2026-11-29, [plan](docs/plans/plan-url-routing.md), [ADR-0041](docs/adr/0041-url-routing.md))
- [x] **UR-1** `utils/routes.js` path ↔ nav mapping + legacy `?v=`/`?l=` rewrite + tests
- [x] **UR-2** `AppShell` nav from `useLocation`, `navigate()` everywhere, `/v/:id` deep link on load and POP
- [x] **UR-3** Feed URL follows the visible video (`/v/<id>`, replace)
- [x] **UR-4** Library collection, Admin tab, Donate tab driven by the URL
- [x] **UR-5** Share links use paths; magic-link handler uses `navigate`
- [x] **UR-6** Tests + vitest/lint/build green
- [x] **UR-7** Prod nginx SPA fallback + `/assets/` 404 (backup `/etc/nginx/canh-labs.com.bak-20261129`); deployed e83b6a0e; prod smoke OK 2026-11-29
- [x] **UR-8** Collection player in the URL (`/library/<id>/play` → `/library/<id>/v/<videoId>`, follows swipes; tile click plays the whole collection from that video); 4f11718a, prod smoke OK 2026-11-29

## Feature: nginx serves HLS segments (2026-11-29, [plan](docs/plans/plan-nginx-hls-segments.md), [spec](docs/specs/spec-nginx-hls-segments.md), [ADR-0042](docs/adr/0042-nginx-serves-hls-segments.md))
- [x] **NH-1** Backup site file + baseline (segment headers, sha256, invalid-name responses) (`/etc/nginx/canh-labs.com.bak-20261129-hls`)
- [x] **NH-2** Write the `location` + CORS `map`, diff shown in the report (applied on owner's go-ahead)
- [x] **NH-3** Apply, `nginx -t`, reload
- [x] **NH-4** Curl acceptance checks from the spec — all spec checks pass
- [x] **NH-5** Browser playback check (segments without `server-timing`, no Range fallback) — video 48 plays over HLS
- [x] **NH-6** Docs: ADR-0042 Accepted, ADR-0031 note, spec Implemented, tracking, memory

## Feature: Admin search — Video Vault + User Accounts (2026-12-02, [plan](docs/plans/plan-admin-search.md))
- [x] **AS-1** BE videos search: `q` on `GET /admin/videos` (title / sourceId / numeric id, AND status), `Specification` + shared `escapeLike` util, tests (0e1a5833)
- [x] **AS-2** BE accounts search: `q` on `GET /admin/accounts` (`findByUserNameContainingIgnoreCase`), tests (e0d7a0e7)
- [x] **AS-3** FE: `useDebouncedValue` hook (Comments refactored onto it), `q` in API/hooks + `keepPreviousData`, search box in both tables, no-results row, i18n en/vi, vitest (fdd6cd1c)
- [x] **AS-4** Verify (tests, coverage, vitest, build), push after approval, prod smoke, tracking — CI green b5f194c1, prod health UP, new jar + FE bundle live; owner UI check pending

## Lite: SUPER_ADMIN disables a user's MFA (2026-12-03, autopilot lite, issue #103, PR #104)
- [x] **MFA-1** BE: `AdminAccountService.disableMfa` (SUPER_ADMIN from DB; self 400, outranked 403, 404, already off 409; clears secret, revokes sessions, evicts cache) + `DELETE /admin/accounts/{id}/mfa` (`@AuditLog`, `@RateLimited(10)`), tests, `AdminRouteContractTest` row (PR #104)
- [x] **MFA-2** BE i18n: `error.account.superAdminOnly`, `error.account.mfaNotEnabled` in en + vi (PR #104)
- [x] **MFA-3** FE: `disableAccountMfa` API, `useDisableAccountMfa` hook, `lock_open` button + confirm in `AdminAccountTable`, `sticky-actions`, i18n en/vi, vitest (PR #104)

## Feature: JDK 25 LTS, no preview (2026-12-05, [plan](docs/plans/plan-jdk-25-upgrade.md), [ADR-0043](docs/adr/0043-jdk-25-lts.md))
- [x] **JV-1** Replace `StructuredTaskScope` (TaskUtils, VideoStorageServiceImpl) with virtual-thread `ExecutorService`; drop `--enable-preview` (pom, entrypoint); tests; still `release 24` (1aa4a7d7)
- [x] **JV-2** Prod VM: Temurin 25 in `/opt/jdk/jdk-25`, OTel agent upgrade, `startServer.sh` → jdk-25 without preview, restart + checks (owner go-ahead) — done 2026-12-05: Temurin 25.0.5.1+2, agent 2.34.0.2, backup startServer.sh.bak-20261205092745, 10 min healthy
- [x] **JV-3** Build on 25: pom release 25, JaCoCo 0.8.14, Dockerfile temurin 25, CI/autopilot setup-java 25 (7e392754; prod runs class 69 jar)
- [x] **JV-4** Docs/Golden Path to JDK 25, ADR-0043 Accepted, ADR-0040 note, tracking, memory

## Feature: Reaction & playlist cache (2026-12-05, [plan](docs/plans/plan-reaction-playlist-cache.md))
- [x] **RC-1** `PlaylistCache` (10 min, configurable, negative results too) in `HlsPlaybackServiceImpl.findPlaylist` + invalidation at status/visibility/delete/HLS write paths, tests (b50be29f)
- [x] **RC-2** `ReactionSummaryCache` (60 s, configurable, shared counts only) checked outside the transaction; `myReaction` per user; evict on react/remove, invalidate on video/user changes, tests (e770591a)
- [x] **RC-4** Library cache: `CollectionCache` 10 min for public list + public collection video pages, no tx on hits, evicted by collection writes and `FeedCache.onInvalidate` (catalog changes)
- [x] **RC-3** Push after approval, prod smoke, rerun API ramp load test (+pidstat), report Run 4, tracking — deployed c381ab37 + library cache b2f7c1f8; Run 4: peak ≈ 414 req/s, 0 HTTP 500, 25 Hikari acquires for ≈ 31.6k requests

## Feature: Cold start and warm-up (2026-12-06, [plan](docs/plans/plan-cold-start-warmup.md))
- [x] **WU-1** Warm-up `SmartLifecycle` before Tomcat listens: feed (both HLS flags), public collections, top-10 reaction + playlist, payment config, JSON rounds; time budget, never fails startup; tests (1ac3301b)
- [x] **WU-2** Server-only `stopServer.sh`: SIGTERM + wait ≤ 35 s, `kill -9` fallback; `SHUTDOWN_TIMEOUT` 10 s (2cbd924a); stops now take 2–13 s
- [x] **WU-3** Deploy + verify (Run 8): warm-up alone no gain; root causes fixed: view counts batched (c8f45586), nginx `limit_conn 200` + upstream 127.0.0.1 (server-only), app shedding safety net 256 (fa6f1360, bfb87a6a). Errors after restart 65 % → 28 % fast 503s, p50 0.3 s, 0 pool timeouts; < 5 % not met (JIT CPU on 1 vCPU)
- [x] **WU-4** Docs: plan Outcome, report Run 8 (md), tracking, memory

## Fix: Notification unread count cap (2026-12-07, issue #105, lite, no plan file)
- [x] **UC-1** `NotificationRepository.countUnreadCapped(userId, cap)` native `LIMIT` query + `UNREAD_CAP = 100`, replaces `countByUserIdAndReadAtIsNull`
- [x] **UC-2** `NotificationServiceImpl.unreadCount` and `InMemorySsePublisher` (register + unreadChanged) use the capped count
- [x] **UC-3** Tests updated (`InMemorySsePublisherTest`, `NotificationServiceImplTest`); qa-twice 44/44; owner: `EXPLAIN (ANALYZE)` check after deploy

## Fix: Explore filter bar overflows on mobile (2026-12-08, issue #109, lite, no plan file)
- [x] **FB-1** Mobile (<=768px) CSS: hide the no-op "Lọc" button and divider, tighter padding/gap, sort options shrink and scroll (`index.css`)
- [x] **FB-2** CSS regression test in `ExploreView.test.jsx` (reads the 768px block; fails without FB-1); qa-twice 6/6

## Feature: AI Video Chat (2026-12-08, [plan](docs/plans/plan-ai-video-chat.md), [spec](docs/specs/spec-ai-video-chat.md), [ADR-0044](docs/adr/0044-ai-video-chat-pgvector.md))

- [x] **AC-0** Ops: prod Postgres → `pgvector/pgvector:pg17-bookworm` (PG 17.5 → 17.12, same glibc 2.36, same volume) on 2026-12-09: fresh backup + scratch restore (counts equal, vector + HNSW ok), cutover 107 s downtime, port 5432 published as before, host pg_dump 17.12 ok; old container `my-postgres-old-17.5` kept stopped for rollback
- [x] **AC-1** Schema + config: `video_embeddings` (HNSW), `ai_chat_usage`, job seed, `AppProperties.AiChat`, native repositories — push only after AC-0 (1c3699cb, aliases 4730f909; SQL run on a scratch pgvector copy)
- [x] **AC-2** `OpenAiClient` on JDK HttpClient: embeddings + streamed chat, timeouts, cancellation, usage (f46e53c5)
- [x] **AC-3** Embedding sync: debounced sweep on `FeedCache.onInvalidate`, job `ai-chat-embedding-sync`, admin re-index — blocked by AC-1, AC-2 (599910b4; follow-up: rows that fail every time can block the batch)
- [x] **AC-4** Quota + cost: `AiChatQuotaService`, `GET /ai-chat/quota`, `POST /ai-chat/opened` — blocked by AC-1 (ce565c46)
- [x] **AC-5** `POST /ai-chat/messages` SSE: retrieval, prompt, marker parse, whitelist + re-check, events, abort, metrics — blocked by AC-2, AC-3, AC-4 (714aa507; upstream errors before the first delta arrive as an SSE error event, headers already sent)
- [x] **AC-6** Webapp: `sseStream` POST + error body, `api/aiChat.js`, `useAiChat`, `aiChat` i18n (f7a16307)
- [x] **AC-7** Webapp: `AiChatPanel` + entry buttons, cards, quota line, errors; button only when `quota.enabled` (flag) — blocked by AC-6 (8c127aa1; AppShell.routing test flaky under full-suite load, passes alone)
- [x] **AC-8** Rollout 2026-12-09: nginx chat path out of `limit_conn` (server-only), job enabled + backfill 70/70 (cost ≈ 0.0001 USD), `AI_CHAT_ENABLED=true`, Harness flag `ai_video_chat_enabled` → target group `TestChatAIUsers` (default false), browser smoke test (stream, card → /v/23, opened logged), Grafana Observability v18 "AI Chat" row, tech-strategy + ADR-0044 Accepted
- [ ] **AC-F1** Month-to-date cost gauge `ai.chat.cost.usd` (spec FR-8) + Grafana panel with an 80 % alert — missing in AC-4/AC-5
- [ ] **AC-F2** First token 2.8–3.5 s vs target ≤ 2 s: measure embedding vs model time, consider a faster chat model or reuse the query embedding
- [x] **AC-F3** Suggestion quality: AI thumbnail summaries join the embedded text and the candidate block (ADR-0044 amendment 2026-12-10) 71bd57df — prod 2026-12-10: 70/70 summaries, 0 failed; landscape query 1 → 4 cards, "núi và ánh trăng" finds Sơn Thuỷ + Phong Canh from the image alone
- [ ] **AC-F4** Embedding sweep: rows that fail every time block the batch (AC-3 note) — skip known-failing hashes
- [ ] **AC-F5** Chat dialog focus trap / Escape handling (a11y); `AppShell.routing.test.jsx` flaky under full-suite load

## Feature: AI Admin Analytics

Plan: `docs/plans/plan-ai-admin-analytics.md` · Spec: `docs/specs/spec-ai-admin-analytics.md` · ADR-0045

- [x] **AA-1** OpenAI streamed tool calls in `OpenAiClient` (tools, tool_choice, `ChatResult.toolCalls`) 8d347aa9
- [x] **AA-2** `AdminAnalyticsRepository` + `AdminAnalyticsTools`: 10 read-only aggregate tools, validation, role re-check, audit + counter, forbidden-field scan test 4544e047 — 15 queries run on a prod copy, each < 15 ms, revenue matches hand SQL
- [x] **AA-3** Admin tool loop in `AiChatServiceImpl` (≤ 4 calls / 3 rounds, `status` SSE event); non-admin path unchanged 5e57501c — shared `utils/AdminRoles`, kill switch `AI_ANALYTICS_ENABLED`
- [x] **AA-4** Webapp: Markdown tables, "Đang lấy số liệu…", admin starters 937fd9cf
- [x] **AA-5** Rollout: live 2026-12-10; 4 PRD questions matched SQL on prod (audit lines present, tool queries 14–71 ms, answers 3.3–7.3 s); table renders in the panel; ADR-0045 accepted
- [x] **AA-F1** Grafana: Observability v19, row AI Chat panels 36–39 (tool calls by tool, calls in range, failed calls, `ai.analytics` audit log)
- [ ] **AA-F2** Relative periods: "7 ngày qua" became 8 days and "24h qua" two calendar days (tools take dates only) — tighten the prompt or add an hours parameter

## Feature: AI Help Docs

Plan: `docs/plans/plan-ai-help-docs.md` · PRD: `docs/prd/PRD-ai-help-docs.md` · ADR-0045 amendment

- [x] **HD-1** User help docs (13 files, `audience: all`) written from code
- [x] **HD-2** Admin help docs (10 files, `audience: admin`)
- [x] **HD-3** Workflow help docs (4 files)
- [x] **HD-4** `help_chunks` table, chunker, hash-diff sync (startup, job, re-index), docs packaged into the jar 17f5b3e1 — SQL checked on a throwaway pgvector DB (upsert, audience filter); 27 docs in the build
- [x] **HD-5** `search_help` tool for all chat users (audience from role, distance floor), prompt rules 2daec16a — kill switch `AI_HELP_ENABLED`
- [x] **HD-6** Rollout + eval (2026-12-10, admin account): 216 chunks from 27 docs; user questions 10/10 from the right section; admin 10/10 after adding two step sections to admin/quan-ly-video.md (run 1: 8/10); 4.3–10 s per answer; non-admin audience filter covered by tests only
- [x] **HD-F2** Latency: help answers 4.3–10 s vs PRD p95 ≤ 6 s (extra tool round + ~8k input tokens) — 2026-12-12: after a search_help call the next rounds get a compact candidate block (id + title only), `rounds=` added to the AI_CHAT log; sequence diagram updated. Deployed cadbeb80. Prod check 2026-12-12 (admin, browser total per answer): 8.3 s / 4.9 s / 5.9 s, answers correct. Server log: inTok ≈ 8.1k → 7.0k (−13 %), totalMs 4.7–8.0 s vs 3.1–7.8 s before → no latency gain; firstTokenMs (2.5–6.9 s) = two serial OpenAI rounds, not tokens. Closed by owner 2026-12-12 as is; pre-retrieving help chunks (skip the tool round) stays an option
- [ ] **HD-F3** Grafana panel for `ai.help.search` (hits, top distance) and a check with a non-admin account
- [ ] **HD-F4** Premium perks are not listed anywhere in code/docs: owner to provide the list for user/ung-ho-premium.md
- [x] **HD-F1** AI chat refusals returned 500 (Accept: text/event-stream only) → 409/429/400 JSON 8a1984c5

## Fix: AI chat code review (2026-12-13, /code-review of the whole AI chat, lite, no plan file)

- [x] **RV-1** help_chunks kept the old audience when only front matter changed all → admin (hash excludes audience): sync now compares the stored audience
- [x] **RV-2** An answer that was only the `<<VIDEOS>>` line did not count toward the daily quota: count when the videos event is sent
- [x] **RV-3** max-streams could be exceeded by concurrent starts (check and increment not atomic): `tryStartStream()` reserves the slot atomically, 503 when full
- [x] **RV-4** Any text after `<<VIDEOS>>[ids]` dropped all video cards: parser reads the leading `[...]` and ignores the rest
- [ ] **RV-5** MarkerStream shared across tool rounds: an early marker hides later rounds' text
- [ ] **RV-6** Emitter timeout (totalTimeout + 15 s) shorter than up to 3 rounds: answer cut with no error event
- [ ] **RV-7** Frontend treats a stream closed without `done` as a complete answer (and resends it as history)
- [ ] **RV-8** Video re-index: no overlap guard, deletes all embeddings first (no candidates while it runs)
- [ ] **RV-9** Help re-index: same (search_help empty while it runs, double embedding cost)
- [ ] **RV-10** Summary/embedding sync stuck on the oldest always-failing rows (ORDER BY id LIMIT, no failure mark)
- [ ] **RV-11** (nit) Client history may contain fake assistant turns that steer the model

## Feature: STAGING badge in the header (2026-12-13, lite, no plan file)

- [x] **ENV-1** Harness flag `staging_env_enabled` (off or unreadable = prod); public `GET /v1/funny-app/app-info` → `{env: staging|prod}`; header shows a STAGING badge next to FUNNY MOVIES (desktop brand; hidden with the brand on mobile)
- [x] **ENV-2** Flag exists in Harness; deployed d6276a59, prod /app-info returned staging on 2026-12-13 (owner: OK as is)
- [ ] **ENV-3** Pre-existing flaky test: AppShell.routing "Phát" on a collection fails in the full vitest run on main (passes alone); CI does not run frontend tests

## Change: stop poem descriptions for videos (2026-12-13, lite, no plan file)

- [x] **POEM-1** makePoem calls commented out (ingest `VideoStorageServiceImpl.makeDesc`, job `StreamVideoServiceImpl.updateDesc`); new/cleared descriptions stay empty; make-poem job still runs as a no-op; edit-modal hint + 3 help docs updated

## Feature: link preview for shared video links (2026-12-22, ADR-0047)

- [x] **LP-1** ADR-0047: crawlers (by User-Agent) of `/v/{id}` get server-rendered Open Graph HTML; people keep the SPA
- [x] **LP-2** Backend `GET /v1/funny-app/link-preview/v/{id}` (public, HTML-escaped OG tags, 404 for hidden/missing) + tests
- [x] **LP-3** nginx (server-only): bot `map` + rewrite `/v/{id}` → internal location proxied to the app, fallback to `index.html` on 502/504 (applied 2026-12-22, backup /root/canh-labs.com.nginx.bak-20261222150840)
- [ ] **LP-4** Verify on prod with a Facebook UA + Sharing Debugger

## Change: hide the video info overlay (2026-12-23, lite, no plan file)

- [x] **INFO-1** Eye button next to mute hides/shows the creator, title and description overlay (it covered burned-in subtitles); choice kept in localStorage (`videoInfoHidden`), progress bar stays; vi/en labels + tests
- [x] **INFO-2** Mobile collection player: back button is an icon-only disc, mute/info sit beside it (no overlap); AI chat, profile and logout moved from the top-right overlay into the bottom-nav menu (overlay keeps search + notifications); mobile search now works in the collection player (searches that collection)

## Fix: desktop search button in the collection player (2026-12-24, lite, no plan file, issue #112, PR #113)

- [x] **DS-1** `AppShell.jsx`: the desktop header search button shows whenever a reel is on screen (`reelMode`: Home or a Library player), not only on Home
- [x] **DS-2** `AppShell.desktopSearch.test.jsx`: button on Home, in the collection player (click toggles the search), absent on the library grid; fails without DS-1

## Feature: video categories, admin-managed (2026-12-25, ADR-0048, docs/plans/plan-video-categories.md)

- [x] **CAT-1** Migration `video_categories` + `video_sources.category_id`, entity, repository
- [x] **CAT-2** Category service + admin CRUD `/admin/video-categories`
- [x] **CAT-3** Assign category: PATCH `/admin/videos/{id}/category`, bulk `CATEGORY`, admin list filter
- [x] **CAT-4** Public `/video-stream/categories`, `VideoDto.category`
- [x] **CAT-5** Frontend API + hooks
- [x] **CAT-6** Admin Categories tab
- [x] **CAT-7** Admin videos: per-row category select, filter, bulk
- [x] **CAT-8** Explore cards from API
- [x] **CAT-9** Tests (backend + Vitest), coverage >= 90%
- [x] **CAT-10** Docs: tracking.md, help doc

## Feature: video story / creator's notes (2026-12-25, lite, no plan file)

- [x] **STORY-1** `video_sources.story` (TEXT, max 5000), `VideoDto.story`, `AdminVideoDto.story`; admin `PATCH /videos/{id}/details` accepts `story` (absent = unchanged, blank = cleared)
- [x] **STORY-2** Admin edit modal: "Câu chuyện" textarea; player: "Câu chuyện" button (auto_stories) in the action column, only when a story exists, opens a reading modal
- [x] **STORY-3** Tests (backend + Vitest), contract fixtures, help doc

## Fix: modal Save hidden and story not scrollable (2026-12-25, lite, no plan file)

- [x] **MODAL-1** `.app-modal > form` is a shrinkable flex column: a tall edit form now scrolls its body and keeps Save/Cancel on screen (was clipped by the modal's `overflow: hidden`); CSS regression test
- [x] **MODAL-2** `VideoSwiper`: the window-level wheel and arrow-key handlers skip while a dialog is open, so the story dialog scrolls instead of switching videos; regression test fails without the fix

## Fix: black bars above/below 9:16 videos on tall phones (2026-12-25, lite, no plan file)

- [x] **FIT-1** `videoFit()` in `utils/videoModel.js`: portrait clips with width/height 0.5–0.625 use `object-fit: cover` once their size is known (fills a 9:19.5 phone, trims ~6% per side); landscape and other ratios keep `contain` (1d90577f); tests in `VideoPlayer.class.test.jsx`

## Fix: eye (info) button slid with the video (2026-12-25, lite, no plan file)

- [x] **EYE-1** Info-overlay state moved to `VideoSwiper` (`utils/videoInfoPref.js`); the eye button renders outside `.video-card-inner` like mute, `VideoPlayer` takes `showInfoButton={false}` + controlled `infoHidden`; tests in `VideoSwiper.actions` and `VideoPlayer.info`

## Feature: fullscreen button for landscape videos (2026-12-25, lite, no plan file)

- [x] **FS-1** `VideoPlayer` reports the clip size (`onFrameSize`); `VideoSwiper` shows a fullscreen button next to mute/eye (outside the slide layer) only for landscape clips
- [x] **FS-2** `utils/fullscreen.js`: element fullscreen + landscape orientation lock (Android/desktop), native iOS player fallback (`webkitEnterFullscreen`); `.video-card:fullscreen` CSS; tests in `fullscreen.test.js` and `VideoSwiper.actions`

## Security: encrypt TOTP (MFA) secrets at rest (2026-12-26, ADR-0049)

- [x] **MFA-0** Audit: `users.mfa_secret` held plain Base32 (CWE-312); not exposed by DTOs or logs
- [x] **MFA-1** ADR-0049 (Accepted by owner)
- [x] **MFA-2** `crypto/MfaSecretCipher` (AES-256-GCM, `v1:` prefix, key `MFA_ENC_KEY`) + `MfaSecretConverter` on `User.mfaSecret`
- [x] **MFA-3** `startup/MfaSecretEncryptionOnStartup` re-encrypts plaintext rows (`UserRepo.findPlainMfaSecrets` / `replaceMfaSecret`)
- [x] **MFA-4** Tests: `MfaSecretCipherTest`, `MfaSecretEncryptionOnStartupTest`; `mvn verify` green
- [x] **MFA-5** `MFA_ENC_KEY` added to prod env (backup kept), pushed 17504c5c; prod: health UP, log "Encrypted 1 plaintext MFA secret(s)", DB 1 `v1:` / 0 plaintext, no errors

## Feature: distributed job lock (2026-12-28, plan `docs/plans/plan-distributed-job-lock.md`, ADR-0050)
- [x] **JL-1** Lock store: migration `202612280001-job-lock.sql`, `JobLock` entity, `JobLockRepository` (acquire/renew/release/releaseAll/findLocked), `ClusterJobLock` port + `PostgresClusterJobLock` (holder id, `@PreDestroy`), `AppProperties.Jobs.Lock` + validation; unit tests; app boots — `0baa0f79` (app boot + real-DB SQL check moved to JL-5)
- [x] **JL-2** `SlotCronTrigger`: planned fire instant proven with real `SimpleAsyncTaskScheduler` (fallback `cron.next(start-30s)` if not) — `be8dbb5e`: fallback used (`SlotCronTrigger.currentSlot`, start-30s look-back, +1s early tolerance)
- [x] **JL-3** Wire `DynamicJobScheduler` (acquire/renew/release, WARN/ERROR, cluster `isRunning`/`runNow`/`runningNames`) + `ScheduledJobServiceImpl.list()`; tests updated (after JL-1, JL-2) — `895168f1`
- [x] **JL-4** `DynamicJobSchedulerClusterTest` with `InMemoryClusterJobLock`: EC-1/2/3/4/6/8/9/10/15 (after JL-3) — `91a5416e` (seeded bug: 26/27 fail)
- [x] **JL-5** Spec SQL checked in two psql sessions on local Postgres; result in plan Progress Log (after JL-1) — all checks match on PG 17.12 (throwaway container)
- [x] **JL-6** Docs: ADR-0050 Accepted, ADR-0023 note, PRD/spec Approved, mkdocs nav, tracking ✅ (after JL-3..5) — `d9e371d9` + statuses (ADR Accepted, PRD Approved)
- [x] **JL-7** Ship: gates, commit, ask before push, CI, prod check `job_lock` row (after JL-6) — pushed `7c726f41`, CI green; prod 04:15 fires locked + 1 run each, 0 errors

## Fix: fresh-DB Liquibase bootstrap (2026-12-28, lite, no plan file)
- [x] **MIG-1** `00-pre-liquibase-baseline.sql` (users, share_links; precondition MARK_RAN on existing DBs) + rename misnamed `202504300001/2-*` → `202604300001/2-*` (ran 2026-04-30); `api/CLAUDE.md` DB setup. Checked: empty DB boots (60 changesets, schema = prod); prod copy with renamed `databasechangelog.filename` boots (baseline MARK_RAN); without it boot fails — `2ac3744c`
- [x] **MIG-2** Prod: `UPDATE databasechangelog SET filename` for the 2 renamed files BEFORE push; then push, CI, prod boot check — done 2026-12-28: 2 rows renamed, CI green after a SonarCloud 502 rerun, prod UP, baseline MARK_RAN, 0 errors

## Refactor: all caches through AppCacheFactory (2027-01-01, lite, no plan file)
- [x] **CF-1** `AppCacheFactory`: `Duration` TTL + expire-after-access variants; move 10 direct Guava caches (Collection, CredentialsVersion, Feed, GitHubIssueState, Incognito, Playlist, ReactionSummary, SlidingWindowRateLimiter, PermissionService, ImportUrlResolver) to `AppCache`; behavior unchanged — `55470fa6` (+ VideoCacheImpl.accessCounter; ImportUrlResolver moved to service/impl to avoid a package cycle; `AppCache.size()`)
- [x] **CF-2** Guard test: no `CacheBuilder` outside `GuavaAppCache`; `tech-strategy.md` rule "new caches via AppCacheFactory" — `c8128bb7`; clean verify 2767 tests, LINE 96.58%; app boots on empty DB

## Refactor: maintainability follow-ups (2027-01-02, from the BE architecture review, lite)
- [x] **MT-1** Package-by-feature: split `service/impl` (60 files) and the flat `service/*.java` interfaces into `service/<feature>/` (interface + impl together, like `service/aichat`); update CLAUDE.md/tech-strategy convention — `06a819d7` (13 feature packages; cycle-forced moves to `support`: Converter, BulkResultCollector, ChatGptService, VideoAccessService)
- [x] **MT-2** Split `AiChatServiceImpl` (18 dependencies) and `AppProperties` (308 lines) into per-feature config classes (after MT-1) — `3ae38220` aichat (295 lines, 7 deps; Retriever/Toolbox/UsageRecorder), `24fee7be` 13 per-feature properties classes, AppProperties 50 lines; clean verify 2788 tests, LINE 96.63%; boots on empty DB
- [x] **MT-3** Server-only config into repo `infra/` (nginx, startServer/stopServer, JVM flags), sensitive values masked; systemd unit so app + DB start after reboot — `infra/` (nginx, alloy, deploy script, systemd unit, README; secrets masked), api/startServer.sh + stopServer.sh synced with VM (OTEL secrets from .env); unit enabled on the VM 2027-01-02

## Feature: AI chat `recent_videos` analytics tool (2027-01-02, lite)
- [x] **RV-1** Admin analytics tool `recent_videos`: newest N videos (id, title, created date VN, status, visibility, HLS status), optional from/to; fixes "AI says no videos uploaded" (only `video_stats` counts existed) — `4cd2c6f0` tool + SQL (checked on prod DB, VN time), prompt line `368c792d`; clean verify LINE 96.61%

## Feature: AI chat view stats fix (2027-01-02, lite)
- [x] **VS-1** `top_videos` wording: "lượt xem / most viewed" → real view counts; `viewers` labelled "signed-in viewers" in answers; prompt line — `9edefe8d`
- [x] **VS-2** `video_view_daily(video_id, day, views)`: written by `ViewCountBuffer` flush in the same transaction as `view_count`; new `top_videos` metric `views` per period (data starts at deploy) — `745f33e1`; clean verify LINE 96.63%; local boot: migration ran, 3 views → view_count 3 + daily row 3
