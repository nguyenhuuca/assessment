# PRD: Move HLS segments to Cloudflare R2

## Overview

**Status:** Draft
**Author:** Claude (from `/scope` with the owner, 2026-12-06)
**Date:** 2026-12-06
**Version:** 1.0
**Tracking:** `docs/tracking.md` row "HLS on Cloudflare R2"
**PR-FAQ:** N/A (infrastructure change of an existing feature, no new user-facing initiative)
**Stakeholders:** owner (nguyenhuuca, SUPER_ADMIN), viewers of funnyapp.canh-labs.com

## Problem Statement

HLS segments (`seg_N.ts`) are served by the single production VM (1 vCPU / 2 GB). Since [ADR-0042](../adr/0042-nginx-serves-hls-segments.md) nginx reads them from disk instead of Spring, but every byte still leaves the VM and is TLS-encrypted on its one CPU, on the way to Cloudflare and then the viewer. Cloudflare does not cache `.ts` by default (`cf-cache-status: DYNAMIC`), and its terms only allow serving video through the CDN when the files live on a Cloudflare service (Stream, Images, R2). Turning on a cache rule for segments on the VM would put the account at risk.

The people affected are viewers (playback competes for the same CPU as the API) and the owner (bandwidth and CPU of the VM decide how many people the site can serve).

### Evidence

**Quantitative Evidence**
- Load test 2026-12-03 ([report](../reports/load-test-2026-12-03-v48.md), run 2): a guest visit of `/v/48` moved ≈ 350 Mbit/s at 100 req/s, mostly segments; nginx and the kernel used a large share of the CPU.
- Load test run 4 (2026-12-05, after the API caches): peak ≈ 414 req/s with the CPU at 2 % idle (java 58 %, nginx 14 %, kernel 23 %). The CPU, not the database, is now the limit.
- Today 14 videos have an HLS rendition, 256 MB on the VM disk (`/opt/funnyapp/video-cache/hls`). That fits in R2's free storage tier with a wide margin.
- Segment responses carry `cache-control: public, max-age=31536000, immutable` but are `DYNAMIC` at Cloudflare: every view reaches the VM.

**Qualitative Evidence**
- Owner, 2026-12-05: the resize to 2 GB fixed memory, the remaining lever is CPU; moving video off the VM was the recommended next step.
- Cloudflare's terms (2023 update): video served through the CDN must be hosted on a Cloudflare service such as R2.

## Goals & Success Metrics

| Goal | Metric | Target |
|------|--------|--------|
| Segments of migrated videos no longer pass through the VM | nginx access log: requests to `…/hls/<id>/seg_*.ts` for migrated ids | 0 after migration (only playlists remain on the VM) |
| All HLS videos migrated | Videos with HLS READY whose storage is R2 / all HLS READY videos | 100 % (14 / 14 today) |
| No extra cost | R2 storage and operations on the Cloudflare bill | Within the free tier (< 10 GB stored, < 10 M reads / month) |
| No playback regression | Manual smoke on desktop + mobile for every migrated video; Range fallback still works for non-HLS videos | Every migrated video plays; no new player errors |

> **Assumption:** there is no client-side playback error telemetry today, so "no regression" is checked by smoke tests rather than a measured error rate.

## User Stories

### SUPER_ADMIN (owner)

- As a SUPER_ADMIN, I want to migrate one video's HLS to R2 from Admin → Video Vault so that I can try R2 on a single video before moving the rest.
  - Acceptance: a "Move to R2" action on an HLS READY video starts a background migration; the row shows its storage state (VM, moving, R2, failed) and updates without a page reload; when done, the video plays and its segments load from the R2 domain.
- As a SUPER_ADMIN, I want to select many videos and migrate them in one action so that moving the whole library does not take one click per video.
  - Acceptance: the existing bulk action bar offers "Move HLS to R2"; videos that are not HLS READY or already on R2 are reported as skipped; the result notice shows succeeded / skipped / failed counts like the other bulk actions.
- As a SUPER_ADMIN, I want a failed migration to leave the video playing from the VM and tell me why so that a failure never breaks playback.
  - Acceptance: on any upload or verification error the video keeps serving from the VM, the row shows "failed" with a short reason, and the action can be retried.

### Viewer

- As a viewer, I want videos to start and play as before so that the move is invisible to me.
  - Acceptance: same player, same URL of the video page and of the playlist; only segment URLs inside the playlist change.

## Requirements

### Functional Requirements

| ID | Requirement | Priority | Notes |
|----|-------------|----------|-------|
| FR-1 | Each `VideoSource` with HLS records where its segments are stored: VM (default) or R2, plus a migration state (moving / failed + reason) | Must Have | New Liquibase migration in `api/src/main/resources/db/changelog/sql/` |
| FR-2 | Migrating a video uploads every file of its HLS folder (playlist + segments) to the R2 bucket under `hls/<fileId>/`, then verifies the objects (count and sizes) before switching the video to R2 | Must Have | Switch only after verification, so a partial upload is never served |
| FR-3 | Migration runs in the background, one video at a time, and survives a restart (a video left "moving" is resumed or reset) | Must Have | Same shape as the HLS transcode queue (`HlsTranscodeWorker`) |
| FR-4 | `GET …/hls/{fileId}/playlist.m3u8` stays on Spring with today's access checks (READY, PUBLISHED, not HIDDEN); for a video on R2 it rewrites each segment line to the absolute R2 URL (`https://<r2-domain>/hls/<fileId>/seg_N.ts`) | Must Have | Playlist cache (RC-1) is evicted when a video switches storage |
| FR-5 | Admin → Video Vault shows the storage state per HLS video and a "Move to R2" row action | Must Have | SUPER_ADMIN only, like the HLS toggle today |
| FR-6 | Bulk action "Move HLS to R2" in the existing bulk bar, with skipped / failed reporting through `BulkResultDto` | Must Have | Extends `AdminVideoBulkServiceImpl` actions |
| FR-7 | R2 objects are served with `Content-Type: video/mp2t` (segments), `Cache-Control: public, max-age=31536000, immutable`, and CORS allowing `https://funnyapp.canh-labs.com` (hls.js loads segments with XHR) | Must Have | Bucket CORS + object metadata |
| FR-8 | A global kill switch (config / feature flag) makes every video serve segments from the VM again, as long as the local copy exists | Should Have | Safety net while per-video rollback is out of scope |
| FR-9 | Disabling HLS or deleting a video that is on R2 also deletes its R2 objects | Should Have | Otherwise orphan objects stay in the bucket |
| FR-10 | Migration progress (files uploaded / total) visible on the row while moving | Nice to Have | |

### Non-Functional Requirements

| ID | Requirement | Target |
|----|-------------|--------|
| NFR-1 | Performance | Playlist response unchanged (served from the RC-1 cache); a segment from R2 starts no slower than from the VM for a viewer in Vietnam (spot check) |
| NFR-2 | Availability | A failed or interrupted migration never makes a video unplayable; R2 outage is covered by the kill switch (FR-8) |
| NFR-3 | Security | R2 write credentials only in the server `.env` (never in the repo, logs or responses); bucket is public **read** only through the custom domain; listing disabled; admin endpoints require SUPER_ADMIN |
| NFR-4 | Cost | Stay within R2's free tier for the current library (≈ 256 MB, 14 videos) |
| NFR-5 | Resource use on the VM | Upload runs one video at a time with bounded memory (streamed upload), so the API is not slowed noticeably during a bulk migration |

## Scope

### In Scope

- Migration of an existing HLS READY video to R2, one by one (row action) or in bulk (bulk action bar)
- Storage state per video and its display in Admin → Video Vault
- Playlist rewriting to absolute R2 segment URLs for migrated videos
- R2 bucket public through a custom domain on the `canh-labs.com` Cloudflare zone, CORS for the webapp origin
- Global kill switch back to VM-served segments (Should Have)

### Out of Scope

- New videos uploaded straight to R2 after transcoding (v2; v1 migrates after the fact)
- Per-video rollback from R2 to the VM from the UI (v2; the kill switch covers emergencies)
- Deleting the VM copy after migration to free disk (v2, once R2 has run for a while)
- Moving the Range (`.mp4`) fallback files or thumbnails to R2
- Signed URLs or a Cloudflare Worker in front of the bucket (segments are already public by name today)
- Cloudflare Stream

## Dependencies

| Dependency | Owner | Status | Risk |
|------------|-------|--------|------|
| Cloudflare R2 enabled on the account, bucket created | Owner | Not started | Low |
| Custom domain for the bucket (e.g. `media.canh-labs.com`) on the `canh-labs.com` zone | Owner | Not started | Low |
| R2 API token (S3-compatible access key, write access to the bucket only) stored in `/opt/funnyapp/.env` | Owner | Not started | Med (secret handling) |
| S3-compatible client library in the API (new dependency) | Engineering | Needs an ADR | Med |
| HLS on VM (ADR-0031, ADR-0042) and playlist cache (plan-reaction-playlist-cache RC-1) | Engineering | Done | Low |
| Admin bulk actions (ADR-0036) | Engineering | Done | Low |

## Risks & Mitigations

| Risk | Likelihood | Impact | Mitigation |
|------|------------|--------|------------|
| Partial upload served to viewers | M | H | Switch storage only after verifying every object (FR-2) |
| CORS or content-type wrong on R2 → hls.js fails | M | H | FR-7 + migrate one video first and smoke it on desktop and mobile before bulk |
| Players holding an old playlist (relative URLs) while the VM copy remains | L | L | VM copy is kept in v1, so both URL sets keep working |
| R2 or custom-domain outage | L | H | Kill switch (FR-8); VM copy kept |
| R2 credentials leak | L | H | Token scoped to one bucket; only in `.env`; masked in logs |
| Migration uses too much CPU/RAM on the 1 vCPU VM | M | M | One video at a time, streamed upload (NFR-5); run bulk off-peak |
| Orphan objects after delete / HLS disable | M | L | FR-9 |
| Cloudflare terms change for R2 | L | M | R2 is the documented path for video; revisit if terms change |

## Open Questions

- [ ] Exact custom domain name (`media.canh-labs.com` or another)?
- [ ] Should the kill switch be a Harness feature flag (like `hls_streaming_enabled`) or an `.env` setting?
- [ ] After how long on R2 should the VM copies be deleted (v2)?
- [ ] Do we also want Admin to show bucket usage (size / object count)?

## Appendix

### Mockups/Wireframes

No design spec yet. Video Vault already shows an HLS column with a status badge and the SUPER_ADMIN HLS toggle; the storage state can sit next to that badge ("VM" / "R2" / "Đang chuyển…" / "Lỗi"), and "Move to R2" joins the row actions menu and the bulk action bar.

### Research

- [ADR-0031 HLS streaming](../adr/0031-hls-streaming.md), [ADR-0042 nginx serves segments](../adr/0042-nginx-serves-hls-segments.md), [ADR-0036 admin bulk actions](../adr/0036-admin-bulk-actions.md)
- [Load test report](../reports/load-test-2026-12-03-v48.md) (runs 2 and 4)
- Cloudflare: [Goodbye section 2.8 — new terms of service](https://blog.cloudflare.com/updated-tos/) (video on the CDN must be hosted on a Cloudflare service such as R2)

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

1. [ ] **Architect Review**: storage abstraction, S3 client library, playlist rewriting, kill switch
   - Trigger: `/architect`
   - Output: ADR (`docs/adr/0044-hls-on-r2.md`)

2. [ ] **UI/UX Designer**: storage badge and actions in Video Vault (small; may live in the spec)
   - Trigger: `/ui-ux-designer`
   - Output: Design Spec (`docs/specs/design-spec-hls-r2-migration.md`) if needed

3. [ ] **Spec + sequence diagrams**: `/spec` → `docs/specs/spec-hls-r2-migration.md`, `docs/sequence/sequence-hls-r2-migration.md`

4. [ ] **Engineering Estimate**: `docs/plans/plan-hls-r2-migration.md`
   - Then decompose: `/swarm-plan docs/specs/spec-hls-r2-migration.md`

**Related Artifacts**:
- ADR: TBD
- Design Spec: TBD
- Implementation Plan: TBD

---

## Version History

| Version | Date | Author | Changes |
|---------|------|--------|---------|
| 1.0 | 2026-12-06 | Claude (with owner) | Initial draft from `/scope`: success = segments off the VM; v1 = per-video + bulk migration; public bucket on a custom domain |
