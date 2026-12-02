# Plan: Admin search (Video Vault + User Accounts)

| Field | Value |
|-------|-------|
| Status | ✅ Done (deployed b5f194c1, 2026-12-02) |
| Date | 2026-12-02 |
| Size | Small feature (~1 day): plan only, no PRD / sequence diagram |
| Related | [ADR-0007](../adr/0007-admin-dashboard.md) (admin dashboard), [ADR-0041](../adr/0041-url-routing.md) (`/admin/<tab>`) |

## Problem

Admin → **Video Vault** (also used by **Flagged Logs**) and Admin → **User Accounts** are paged 20 rows at a time, with no way to find a video or an account except paging through the list. The Comments tab already has a search box (`AdminCommentTable.jsx:185-201`, server-side `q`).

## Current state (explored 2026-12-02)

| | Videos | Accounts |
|---|---|---|
| Endpoint | `GET /admin/videos?page&size&sort&status` (`AdminVideoController.java:60-69`, default `id DESC`) | `GET /admin/accounts?page&size&sort` (`AdminAccountController.java:55-64`, default `id ASC`) |
| Service | `AdminVideoServiceImpl.java:89-94` → `findAllByStatus` / `findAll` | `AdminAccountServiceImpl.java:44-46` → `userRepo.findAll` |
| Repo | `VideoSourceRepository` (no `JpaSpecificationExecutor`) | `UserRepo` (`JpaRepository` only) |
| Hook | `useAdminVideos(page, status)`, key `['admin','videos',page,status]` (`useAdmin.js:15-21`, polls 5 s while HLS runs) | `useAdminAccounts(page)`, key `['admin','accounts',page]` (`useAdmin.js:31-36`) |
| Searchable fields | `title`, `sourceId` (YouTube id / Drive file id), `id`. No uploader column | `userName` (holds the email) |

Reusable patterns:
- Server: `AdminCommentServiceImpl.java:217-236` — `Specification` + `cb.like(cb.lower(...), "%"+escapeLike(q)+"%", '\\')`.
- Client: `AdminCommentTable.jsx:88-97` — inline 300 ms debounce, `search` vs `q` state, page reset to 0; `.admin-filters .app-input` CSS (`styles/index.css:2506-2527`).

## Decisions

- **Server-side search** (the lists are paged on the server, so client filtering would only search the current 20 rows). New optional query param `q` on both endpoints; omitted/blank = today's behaviour. No new endpoint, no new pattern → **no ADR**.
- `q` is trimmed, capped at 100 chars, LIKE wildcards escaped (`\`, `%`, `_`), case-insensitive *contains*.
- **Videos:** match `lower(title)` OR `lower(sourceId)`; if `q` is all digits, also `id = q`. Combined (AND) with the existing `status` filter, so Flagged Logs gets search for free. Sort unchanged (`id DESC`).
- **Accounts:** match `userName` (email), via derived `findByUserNameContainingIgnoreCase(q, pageable)` (Spring Data escapes LIKE wildcards for `Containing`). Sort unchanged (`id ASC`).
- **No index / `pg_trgm`:** tables are small (tens of videos, few users); a sequential scan is fine. Revisit only if the admin list gets slow.
- **Client:** extract the inline debounce into `hooks/useDebouncedValue.js` (3rd use → shared hook) and switch `AdminCommentTable` to it. Search term is local state (not in the URL). Use `placeholderData: keepPreviousData` so typing does not flash the full-page spinner. Page resets to 0 when `q` changes.
- Empty result shows a "No results for “…”" row, not the empty-table state.
- **Change 2026-12-02 (owner):** Video Vault and User Accounts search on **submit only** (Search button or Enter; clear resets), not on debounce, to keep server load down. `#48` searches id 48. Comments keeps its debounced search.

## Tasks

Each task merges to `main` on its own (the API ignores an unknown `q` until the backend lands, and `q` is optional server-side).

| ID | Task | Acceptance criteria | Blocked by |
|----|------|--------------------|-----------|
| AS-1 | **BE videos search**: `VideoSourceRepository extends JpaSpecificationExecutor<VideoSource>`; extract `escapeLike` from `AdminCommentServiceImpl` to a shared util (e.g. `util/LikePattern`) and reuse it there; `AdminVideoService.getVideos(status, q, pageable)` builds a `Specification` (status AND (title OR sourceId OR id)); controller `@RequestParam(required=false) String q` | Tests: blank `q` = old behaviour; title match case-insensitive; sourceId match; numeric id match; `%`/`_` literal; `q` + `status` combined; >100 chars truncated; controller passes `q`; `AdminRouteContractTest` / permission tests still green; coverage ≥ 90 % | — |
| AS-2 | **BE accounts search**: `UserRepo.findByUserNameContainingIgnoreCase(String, Pageable)`; `AdminAccountService.getAccounts(q, pageable)` uses it when `q` non-blank; controller `q` param | Tests: blank `q` → `findAll`; non-blank → trimmed/capped `q` passed; controller passes `q`; existing sort test still green | — |
| AS-3 | **FE**: `hooks/useDebouncedValue.js` (+ test) and `AdminCommentTable` refactored onto it; `getVideos`/`getAccounts` send `q`; `useAdminVideos(page, status, q)` / `useAdminAccounts(page, q)` with `q` in the query key + `keepPreviousData`; search input in `.admin-filters` above both tables (page → 0 on change, clear button); "no results" row; i18n `searchVideos`/`searchVideosPlaceholder`/`searchAccounts`/`searchAccountsPlaceholder`/`noSearchResults` in `en`+`vi` admin.json (technical terms stay English) | Vitest: typing debounces then calls API with `q`; page resets; no-results row; Comments search still works; lint + build green; mobile width OK (input full width under `.admin-tab-select` breakpoint) | — (merge after AS-1/AS-2 for it to be useful) |
| AS-4 | **Verify & land**: `./unittest.sh`/coverage, vitest, build; prod smoke on `/admin/video-vault` and `/admin/user-accounts` with a title, a YouTube id, a numeric id and an email fragment; update `TASKS.md`, `docs/tracking.md` | All gates green; push only after owner approval; prod search returns expected rows | AS-1, AS-2, AS-3 |

## Out of scope

- Search term in the URL (`/admin/video-vault?q=`), sortable columns, status filter for accounts, `creatorEmail` (always null today — separate fix), full-text / trigram search.
