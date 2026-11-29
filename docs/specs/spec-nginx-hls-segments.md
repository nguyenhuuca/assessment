# Feature Specification: nginx Serves HLS Segments

## Metadata

**Status:** Implemented (2026-11-29) · **Date:** 2026-11-29 · **Owner:** nguyenhuuca
**Related ADR:** [ADR-0042](../adr/0042-nginx-serves-hls-segments.md) · **Builds on:** [spec-hls-streaming](spec-hls-streaming.md) · **Plan:** [plan-nginx-hls-segments](../plans/plan-nginx-hls-segments.md)

---

## Overview

HLS segments (`seg_N.ts`) are served by nginx straight from disk instead of by Spring. The playlist and every other endpoint stay in Spring. The player sees no difference: same URL, same status codes and same headers. The change is nginx configuration on the prod VM only; no application code changes.

## Business Rules

- **BR-1** Only segment files are served by nginx. The playlist (`playlist.m3u8`) keeps its DB check in Spring (READY, PUBLISHED, not HIDDEN).
- **BR-2** nginx accepts exactly the names Spring accepts: `fileId` `^[A-Za-z0-9_-]{1,128}$`, segment `^seg_[0-9]{1,5}\.ts$`. Anything else is not handled by the nginx block.
- **BR-3** Nothing outside `/opt/funnyapp/video-cache/hls/<fileId>/` is reachable, and symlinks are never followed.
- **BR-4** Response headers match Spring's segment response (type, cache, CORS).
- **BR-5** Removing the block restores today's behaviour with no other change (Spring's segment endpoint is kept).

## Functional Requirements

### FR-1: Segment location

In the `server` block for `*.canh-labs.com` (`/etc/nginx/sites-available/canh-labs.com`), before or after `location /api/` (regex locations win over the plain prefix `/api/` either way):

```nginx
location ~ "^/api/v1/funny-app/video-stream/hls/([A-Za-z0-9_-]{1,128})/(seg_[0-9]{1,5}\.ts)$" {
    alias /opt/funnyapp/video-cache/hls/$1/$2;
    disable_symlinks on;
    default_type video/mp2t;
    types { }
    add_header Cache-Control "public, max-age=31536000, immutable" always;
    add_header Access-Control-Allow-Origin $hls_cors_origin always;
    add_header Vary Origin always;
}
```

- `types { }` + `default_type` forces `video/mp2t` (the default MIME map would send `.ts` as `video/mp2t` on Debian, but this does not depend on it).
- `always` keeps the headers on the 404 too, so a missing segment fails as a CORS-readable 404 and hls.js falls back to Range (ADR-0031 D8).
- `error_page 404 /error_404.html` of the server block also applies here: a missing segment returns the 404 HTML page with status 404. Status is what hls.js checks, so this is acceptable.

### FR-2: CORS origin map

At file level in the same site file (site files are included inside `http {}`):

```nginx
map $http_origin $hls_cors_origin {
    default "";
    "~^https://([a-z0-9-]+\.)?canh-labs\.com$" $http_origin;
    "~^http://localhost(:[0-9]+)?$"             $http_origin;
}
```

Same origins as `WebSecurityConfig.corsConfigurationSource` (`https://*.canh-labs.com`, `https://canh-labs.com`, `http://localhost:*`). An empty value makes nginx omit the header, so other origins get no CORS grant.

### FR-3: Spring unchanged

`VideoStreamController.getHlsSegment` stays. It still serves segments in local dev, Docker and after a rollback.

## API Changes

None. `GET /v1/funny-app/video-stream/hls/{fileId}/{segment}` keeps its contract (spec-hls-streaming). Only the process that answers it on prod changes.

| Case | Before (Spring) | After (prod) |
|---|---|---|
| valid name, file exists | 200, file | 200, file (nginx) |
| valid name, no file | 404 empty | 404 + 404 page (nginx) |
| invalid name (`seg_1.m3u8`, `x.tmp`, id with `.`) | 400 | 400 (no nginx match → Spring) |
| `..` / `%2e%2e` in the path | nginx normalises the URI first; 400/404 from Spring | same: never matches the block |
| symlink | 404 | 403 (nginx `disable_symlinks`) — still not served |

## Database Changes

None.

## Security Requirements

- **Path traversal (CWE-22):** the regex captures only `[A-Za-z0-9_-]` and `seg_[0-9]+\.ts`, so `..`, `/` and `.` in the id cannot reach `alias`. nginx matches the regex against the decoded, normalised URI; `%2F` decodes to `/`, which the class rejects.
- **Symlinks (CWE-59):** `disable_symlinks on`.
- **No new data exposed:** these files are public today through Spring with no DB check (ADR-0031 D6).
- **CORS:** only the origins Spring already allows.

## Caching Impact

| Layer | Change |
|---|---|
| Browser | Same immutable `Cache-Control` |
| Cloudflare | Unchanged (`DYNAMIC` for `.ts`); a Cache Rule is a separate owner decision (ADR-0042 Option 5) |
| OS page cache | nginx `sendfile` reads through it, as Spring did |
| JVM | No segment traffic |

## Frontend Changes

None.

## Sequence

```mermaid
sequenceDiagram
    participant P as Player (hls.js)
    participant CF as Cloudflare
    participant N as nginx (VM)
    participant S as Spring
    participant D as Disk (video-cache/hls)
    P->>CF: GET …/hls/{id}/playlist.m3u8
    CF->>N: forward
    N->>S: proxy_pass (location /api/)
    S->>S: DB check READY / PUBLISHED / not HIDDEN
    S->>D: read playlist
    S-->>P: 200 playlist (no-cache)
    loop every segment
        P->>CF: GET …/hls/{id}/seg_N.ts
        CF->>N: forward (DYNAMIC)
        N->>N: regex match, alias, disable_symlinks
        N->>D: sendfile seg_N.ts
        N-->>P: 200 video/mp2t, immutable, CORS
    end
    Note over N,S: invalid names skip the regex block → Spring → 400
```

## Non-Functional Requirements

- Segment time to first byte at the origin: p95 < 20 ms (static file), against < 50 ms in spec-hls-streaming.
- No new process, no restart of the JVM; `nginx -t` then `systemctl reload nginx` (zero downtime).

## Edge Cases

- **EC-1 Video deleted or HLS turned off mid-play:** the directory is gone, nginx returns 404, hls.js falls back to Range (as today).
- **EC-2 Re-transcode (ADR-0031 BR-10):** the new directory is renamed in atomically; old segment names may be cached by browsers for a year, same as today (the playlist is `no-cache`).
- **EC-3 Request during the atomic rename:** the path either exists or not; nginx never sees `*.tmp` (not matched).
- **EC-4 nginx block missing (rebuild, rollback):** Spring serves segments; nothing breaks.
- **EC-5 Range request on a segment:** nginx serves partial content natively (Spring did not need to).

## Acceptance Criteria

- [x] `nginx -t` passes; reload causes no downtime.
- [x] A real segment returns 200, `content-type: video/mp2t`, the immutable `cache-control`, and `access-control-allow-origin: https://funnyapp.canh-labs.com` for that origin; body bytes equal the file on disk (same size and sha256).
- [x] The request appears in the nginx access log and **not** in the Spring log/trace (no `server-timing: traceparent` header).
- [x] Origin `https://evil.example` gets no `access-control-allow-origin`.
- [x] `seg_99999.ts` on a valid id → 404; `seg_1.m3u8` and `<id>.tmp/seg_0.ts` → 400 from Spring; `..`/`%2e%2e` paths are never served from disk (4xx from Spring).
- [x] The playlist still comes from Spring (has `server-timing`), and a hidden video's playlist is still 404.
- [x] An HLS video plays end to end in the browser with no fallback to Range.
- [ ] Removing the block and reloading restores Spring-served segments (rollback check, done on a copy with `nginx -t`, not on prod traffic).

Results 2026-11-29: segment sha256 identical (`7cf975fe…`), no `server-timing` on segments, evil origin no CORS header, `seg_99999.ts` 404, `seg_1.m3u8` / `.tmp` 400, `%2e%2e` 4xx from Spring, symlink 403, `localhost:*` origin allowed, browser playback of video 48 over HLS with no Range fallback. Rollback was not exercised on prod; the backup is `/etc/nginx/canh-labs.com.bak-20261129-hls`.

## Open Questions

- Cloudflare Cache Rule for segments (ADR-0042 Option 5): owner to decide separately.

## Version History

| Date | Change |
|---|---|
| 2026-11-29 | Draft |
| 2026-11-29 | Implemented on prod |
