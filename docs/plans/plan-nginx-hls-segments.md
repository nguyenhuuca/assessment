# Plan: nginx Serves HLS Segments

**Date:** 2026-11-29 · **ADR:** [ADR-0042](../adr/0042-nginx-serves-hls-segments.md) · **Spec:** [spec-nginx-hls-segments](../specs/spec-nginx-hls-segments.md) · **Size:** Small (server config only, no app code)

## Goal

Prod nginx serves `…/video-stream/hls/{fileId}/seg_N.ts` from disk with the same names, headers and CORS as Spring; the playlist stays in Spring.

## Tasks

| ID | Task | Where |
|---|---|---|
| NH-1 | Back up the site file (`/etc/nginx/canh-labs.com.bak-<date>-hls`); record a baseline: headers + sha256 of one real segment, and the response of each invalid name in the spec | server |
| NH-2 | Write the change (FR-1 location + FR-2 `map`) and **show the owner the diff before applying** | server |
| NH-3 | Apply, `nginx -t`, `systemctl reload nginx` | server |
| NH-4 | Run the spec acceptance checks with curl (headers, CORS allowed/denied, sha256, 404/400 cases, playlist still from Spring, hidden playlist 404) | local |
| NH-5 | Play an HLS video in the browser; check the network tab shows segments without `server-timing` and no Range fallback | browser |
| NH-6 | Docs: ADR-0042 → Accepted, ADR-0031 D6 note, spec → Implemented, `docs/tracking.md`, TASKS.md, memory (server-only nginx config, reapply on rebuild) | repo |

## Rollback

Restore the backup file, `nginx -t`, reload. Spring's segment endpoint is untouched, so it takes over immediately.

## Risks

- Regex drift between `HlsStorage` and nginx: the spec table is the reference; NH-4 tests both valid and invalid names.
- Server-only config, lost on rebuild: recorded in ADR-0042 and memory, like ADR-0041.
- The `error_page 404` of the server block returns HTML on a missing segment: status stays 404, which is what hls.js checks.
