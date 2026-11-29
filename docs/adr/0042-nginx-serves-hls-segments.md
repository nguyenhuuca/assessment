# ADR-0042: nginx Serves HLS Segments Straight From Disk

## Metadata

**Status:** Accepted (2026-11-29, applied on prod) · **Date:** 2026-11-29 · **Deciders:** nguyenhuuca · **Tags:** infrastructure, nginx, streaming, performance
**Related:** [ADR-0031](0031-hls-streaming.md) (HLS streaming) · [spec-nginx-hls-segments](../specs/spec-nginx-hls-segments.md) · [plan-nginx-hls-segments](../plans/plan-nginx-hls-segments.md) · **Supersedes:** part of ADR-0031 D6 (who serves the segment endpoint) · **Superseded By:** N/A

**Tech Strategy:** ✅ Follows Golden Path. nginx is already the reverse proxy on the VM and already serves static files (the funnyapp SPA, `images.canh-labs.com` thumbnails). No new component.

---

## Context

- ADR-0031 serves HLS from Spring:
  - `GET …/video-stream/hls/{fileId}/playlist.m3u8` checks the DB (READY, PUBLISHED, not HIDDEN);
  - `GET …/video-stream/hls/{fileId}/{segment}` checks only the names (`^[A-Za-z0-9_-]{1,128}$`, `^seg_\d{1,5}\.ts$`), rejects symlinks and streams the file with `FileSystemResource`. **No DB lookup.**
- A viewer fetches one playlist and then one `seg_N.ts` (≈1 MB) every 6–10 s. Segments are almost every HLS request and almost all its bytes.
- Every segment today goes Cloudflare → nginx (`location /api/` → `proxy_pass localhost:8081`) → Tomcat → a virtual thread → disk. The VM has **1 vCPU** and a **256 MB heap**, and has had a virtual-thread deadlock before (memory: prod VT deadlock).
- nginx runs on the same VM as the JVM. The HLS files are in `/opt/funnyapp/video-cache/hls/{fileId}/`, owned by root with modes 755/644, so the nginx worker (`www-data`) can read them as is.
- Checked on 2026-11-29: a real segment returns `200`, `cache-control: public, max-age=31536000, immutable`, but **`cf-cache-status: DYNAMIC`**. Cloudflare does not cache `.ts` by default, so every view of every segment reaches the VM.

## Decision Drivers

1. Take segment traffic off the JVM (CPU, heap, virtual threads) on the 1 vCPU VM.
2. No change in behaviour for the player: same URLs, same status codes for valid requests, same headers (type, cache, CORS).
3. No weaker security: same name rules, no path traversal, no symlink following, no new public paths.
4. Easy rollback: removing one nginx block brings back today's path.

## Considered Options

### Option 1: Keep Spring (status quo)

| Pros | Cons |
|------|------|
| Nothing to change; one place for the rules | Every segment uses a Tomcat thread, a virtual thread and JVM buffers on 1 vCPU |
| Spring traces and metrics for segments | |

### Option 2: nginx serves segments, Spring keeps the playlist *(chosen)*

A regex `location` for the segment path is matched before `location /api/` and serves the file with `alias` + `sendfile`.

| Pros | Cons |
|------|------|
| Zero-copy `sendfile`, no JVM work per segment | The name rules and headers are written twice (Java + nginx) |
| Same rules as today: the segment endpoint never checked the DB | The config lives on the server only (like ADR-0041); must be reapplied on rebuild |
| Playlist (the only access check) stays in Spring | Segments leave Spring traces/metrics (nginx access log still has them) |

### Option 3: nginx serves playlist and segments

| Pros | Cons |
|------|------|
| No JVM work for HLS at all | Loses the READY/PUBLISHED/HIDDEN check: a hidden video's playlist would be served. Rejected |

### Option 4: nginx `X-Accel-Redirect` (Spring checks, nginx sends)

| Pros | Cons |
|------|------|
| One place for the rules | Still one JVM request per segment, which is the cost we want to remove. Rejected |

### Option 5: Cloudflare Cache Rule for segments

| Pros | Cons |
|------|------|
| Repeat views served from the edge, almost no VM traffic | Done in the Cloudflare dashboard (owner only); Cloudflare's terms limit video delivery on the plain CDN |
| Works together with Option 2 | Not a replacement: first views still reach the origin |

Kept as a separate, later step (see Consequences). It is not part of this decision.

## Decision Outcome

**Option 2.** nginx serves `GET /api/v1/funny-app/video-stream/hls/{fileId}/seg_N.ts` from `/opt/funnyapp/video-cache/hls/{fileId}/seg_N.ts`. Spring keeps the playlist and keeps its segment endpoint unchanged, as the fallback when the nginx block is absent (local dev, Docker, rollback).

nginx must match Spring:

| Rule | Spring today | nginx |
|---|---|---|
| `fileId` | `^[A-Za-z0-9_-]{1,128}$` | same character class and length in the location regex |
| segment | `^seg_\d{1,5}\.ts$` | same in the location regex |
| `*.tmp` work dirs | not valid ids (`.` not allowed) | not matched (`.` not in the class) |
| symlinks | rejected | `disable_symlinks on` |
| missing file | 404 | 404 |
| `Content-Type` | `video/mp2t` | `video/mp2t` |
| `Cache-Control` | `public, max-age=31536000, immutable` | same |
| CORS | `*.canh-labs.com`, `canh-labs.com`, `http://localhost:*` | the same origins echoed through a `map`, plus `Vary: Origin` |

Names that fail the regex do not match the nginx block, fall through to `location /api/` and get Spring's 400, as today.

## Consequences

- Measured on prod (2026-11-29): Spring served a 1.1 MB segment in about 4 ms at the origin, while a viewer waited 1–4 s through Cloudflare. The gain is JVM load, not viewer latency: 10 segments cost about 60 ms of JVM CPU before and 0 after. Viewer latency needs the Cloudflare cache (Option 5).
- Positive: segment requests no longer touch the JVM. The VM's heap and virtual threads only see the playlist (one request per view) and the Range fallback.
- Negative: two copies of the segment rules (Java and nginx). The spec lists them, and a smoke test checks both behave the same.
- Negative: the change lives in `/etc/nginx/sites-available/canh-labs.com` only. A server rebuild must reapply it, like ADR-0041. The plan stores the exact block in the repo docs.
- Spring traces and metrics no longer see segments. View counting is unaffected: Grafana counts views from the Range endpoint log lines, not from segments.
- Follow-up (owner decision, outside this ADR): a Cloudflare Cache Rule for `*/video-stream/hls/*.ts` would also take repeat views off the VM.
