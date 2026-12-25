# ADR-0048: Admin-managed video categories

## Metadata

**Status:** Accepted · **Date:** 2026-12-25 · **Deciders:** owner · **Tags:** video, admin, explore, data-model
**Related PRD:** N/A · **Supersedes:** N/A · **Superseded By:** N/A
**Plan:** [plan-video-categories](../plans/plan-video-categories.md)

**Tech Strategy:** ✅ Follows Golden Path (JPA + Liquibase, layered controller → service → repository, React Query)

---

## Context

Videos (`video_sources`) have no category. The Explore page hard-codes three cards (`all`, `funny`, `regular`) in `webapp/src/components/explore/ExploreView.jsx` and filters on `v.category`, which the client guesses from keywords in the title and description (`determineCategory` in `utils/videoModel.js`): anything without "funny/hài/vui/cười…" lands in "Drama", so the split is mostly wrong and cannot be corrected. The owner wants a category on each video, set from the admin page, and wants to manage the category list from the admin page as well (add, rename, reorder, remove) without a code change.

---

## Decision Drivers

- The owner adds or renames categories without a deploy.
- Names show in Vietnamese and English (i18next is the UI standard, ADR-0020).
- Existing videos stay as they are (uncategorized) until an admin assigns them.
- Removing a category must never fail on, or delete, videos.
- Explore keeps one request for the video list; the filter stays client-side.

---

## Considered Options

### Option 1: Fixed enum in code + `category` column

| Pros | Cons |
|------|------|
| Smallest change | Every new category needs a code change and deploy |
| No new table | Labels live in i18n files, not with the data |

### Option 2: `video_categories` table, `video_sources.category_id` FK (chosen)

| Pros | Cons |
|------|------|
| Admin manages the list at runtime | New table, CRUD endpoints and an admin tab |
| Names in vi/en stored with the row | One extra request on Explore for the list |
| FK keeps data consistent | |

### Option 3: Free-text tag column

| Pros | Cons |
|------|------|
| No list to manage | Typos split categories; no labels, icons or order |

---

## Decision

Option 2.

- New table `video_categories`: `id`, `slug` (unique, `^[a-z0-9-]{1,40}$`, never changes after creation, used as the stable key in URLs and on the client), `name_vi`, `name_en` (1–60 chars), `icon` (a Material Symbols name, `^[a-z0-9_]{1,40}$`), `sort_order` int, `active` boolean, `created_at`, `updated_at`.
- Seed rows: `funny`, `drama`, `music`, `other`.
- `video_sources.category_id BIGINT NULL` with FK `ON DELETE SET NULL` and an index. One category per video. Existing rows stay `NULL`.
- Deleting a category leaves its videos uncategorized (the admin confirm dialog shows how many). Hiding is done with `active = false`: a hidden category is not listed on Explore and its videos show only under "All".
- Public API: `GET /video-stream/categories` returns active categories ordered by `sort_order`; `VideoDto` gains `category` (the slug, or `null`; also `null` when the category is hidden).
- Admin API (`@HasPermission(ADMIN)`, `@AuditLog`): CRUD under `/admin/video-categories`, `PATCH /admin/videos/{id}/category` with `{categoryId | null}`, and a `CATEGORY` action in `POST /admin/videos/bulk`.
- Explore builds its cards from the API: "All" plus the active categories; the card gradient comes from a fixed client palette by position, so the table holds no colors.

---

## Consequences

- **Positive:** categories work on Explore for the first time; the owner manages them without deploys.
- **Negative:** one more table and admin tab to maintain; Explore makes one extra small request (cached by React Query).
- **Neutral:** the keyword guess and the hard-coded `regular` key are removed; until an admin assigns categories, the category cards are empty and every video is under "All".
- **Reversibility:** two-way door. The column is nullable and the table is additive; dropping both reverts to the current state.

---

## Security

- All write endpoints are admin-only and audited; inputs are validated by pattern and length (CWE-20).
- Names are rendered as text by React, never as HTML (CWE-79).
- No raw SQL in services; repositories only.
