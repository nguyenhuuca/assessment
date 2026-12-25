# Plan: Video categories (admin-managed)

## Overview

**Status:** In Progress
**Date:** 2026-12-25
**Tracking:** `docs/tracking.md` row "Video categories"
**Related PRD:** N/A (medium feature, owner request)
**Related ADR:** [ADR-0048](../adr/0048-video-categories.md)

## Objective

Give each video an optional category that admins set, let admins manage the category list, and make the Explore category cards actually filter.

## Scope

### In Scope

- Table `video_categories` + `video_sources.category_id` (Liquibase), seed `funny`, `drama`, `music`, `other`
- Admin CRUD for categories (new "Categories" tab), set a video's category (edit modal + table column + filter), bulk set category
- Public list of active categories; `VideoDto.category` (slug)
- Explore cards from the API; vi/en names

### Out of Scope

- Several categories per video, per-user category preferences
- Server-side filtering of `/video-stream/list` (the list is already loaded whole; filter stays client-side)
- Automatic categorization (AI)

## Implementation Steps

### Backend

- [x] **CAT-1 Migration + entity + repository**
  - `db/changelog/sql/202612250001-video-categories.sql`: table, unique slug, seed 4 rows; `video_sources.category_id` + FK `ON DELETE SET NULL` + index
  - `entity/VideoCategory.java`, `repo/VideoCategoryRepository.java`; `VideoSource.categoryId`
- [x] **CAT-2 Category service + admin CRUD**
  - `service/VideoCategoryService` + impl: list (admin: all with video count; public: active, by `sort_order`), create, update (slug immutable), delete (returns affected count)
  - `web/AdminVideoCategoryController` under `/admin/video-categories`: GET, POST, PUT `/{id}`, DELETE `/{id}`; `@HasPermission(ADMIN)`, `@AuditLog`; validation by `Contract`/Bean Validation (slug `^[a-z0-9-]{1,40}$`, names 1–60, icon `^[a-z0-9_]{1,40}$`); duplicate slug → 409
- [x] **CAT-3 Assign category to videos**
  - `PATCH /admin/videos/{id}/category` `{categoryId|null}` (unknown id → 400)
  - `AdminVideoBulkRequest.Action.CATEGORY` + `categoryId` (null = clear)
  - `AdminVideoDto.categoryId`; admin video list accepts `categoryId` filter (`none` = uncategorized)
- [x] **CAT-4 Public API**
  - `GET /video-stream/categories` (active only); `VideoDto.category` = slug of an active category, else null; batch lookup (no N+1)
  - Security config: categories endpoint public like `/list`

### Frontend

- [x] **CAT-5 API + hooks** — `api/categories.js`, `useCategories()` (public), admin query/mutations with invalidation of videos + categories
- [x] **CAT-6 Admin Categories tab** — table (order, icon, slug, vi/en names, active, video count), create/edit modal, delete confirm showing the count
- [x] **CAT-7 Admin videos** — inline category select per row (saves at once, like visibility; used instead of a field in `VideoEditModal`), category filter in `AdminVideoTable`, "Set category" in `BulkActionBar`
- [x] **CAT-8 Explore** — cards = "All" + active categories (name by current language, icon, gradient by position from a fixed palette); hard-coded `CATEGORIES`, the keyword guess `determineCategory` and `catFunny`/`catDrama` keys removed

### Quality

- [x] **CAT-9 Tests** — service + controller tests (validation, 409, delete → SET NULL, bulk CATEGORY, hidden category → null in DTO), `BeanConstructorTest` passes; Vitest for Explore cards, admin tab, edit modal select; coverage ≥ 90%
- [x] **CAT-10 Docs** — `docs/tracking.md` row, TASKS.md, help doc for admins if one covers video editing

## Risks

| Risk | Mitigation |
|------|-----------|
| `ALTER TABLE video_sources` during rolling deploy → Postgres cached-plan errors | Nullable column, no default rewrite; `prepareThreshold=0` already set |
| New bean with 2+ constructors fails boot | Single constructor; `BeanConstructorTest` |
| CORS for new methods | Only GET/POST/PUT/PATCH/DELETE, already allowed |

## Verification

- `mvn verify` green, `npm test` + `npm run build` in `webapp/`
- Local: create category, assign to a video, see it filter on Explore; hide it → card disappears; delete → video uncategorized
- Prod smoke test after deploy (push only after approval)
