# ADR-0041: Path-Based URLs for Every Page and Video (React Router)

## Metadata

**Status:** Accepted · **Date:** 2026-11-29 · **Deciders:** nguyenhuuca · **Tags:** frontend, routing, sharing, nginx
**Related plan:** [plan-url-routing](../plans/plan-url-routing.md) · **Supersedes:** N/A · **Superseded By:** N/A

**Tech Strategy:** ✅ Follows Golden Path. React Router DOM 7 is already the routing choice and `BrowserRouter` already wraps the app. No new library.

---

## Context

The SPA picks its page from React state (`activeNav` in `AppShell`). The address bar always shows `https://funnyapp.canh-labs.com/`, whatever is on screen. Users cannot bookmark a page, the browser Back button leaves the app, and a reload always lands on the default page. Sharing works only through two query links read once at startup: `?v=<videoId>[&c=<commentId>]` and `?l=<collectionId>`.

Prod nginx serves the app with `try_files $uri $uri/ =404`, so any path other than `/` returns 404 today (checked 2026-11-29: `/explore` → 404).

The owner wants the address bar to name what is on screen, like YouTube or Facebook, including the video being watched.

## Decision

1. **Path per page.** The URL is the source of truth for the page; `activeNav` is derived from `location.pathname`.

   | Path | Page |
   |---|---|
   | `/` | Explore (landing, no autoplay preload) |
   | `/feed` | Home feed |
   | `/v/<videoId>` | Home feed on that video; `?c=<commentId>` opens its comments |
   | `/library`, `/library/<collectionId>` | Library, one collection |
   | `/library/<collectionId>/play`, `/library/<collectionId>/v/<videoId>` | Collection player; the URL follows the video while swiping, like the feed |
   | `/history`, `/settings`, `/report` | those pages |
   | `/donate`, `/donate/premium` | Support, Premium tab |
   | `/admin`, `/admin/<tab>` | Admin, tab as kebab case (`/admin/import-video`) |

   Unknown paths render Explore.

2. **Feed follows the video.** Swiping in the feed replaces the URL with `/v/<id>` (`replace`, so Back does not walk every video). Page changes push a history entry. Back/forward onto `/v/<id>` reopens the feed on that video.

3. **Share links use paths.** Video share → `/v/<id>`, collection share → `/library/<id>`. The old `/?v=` and `/?l=` links keep working: they are rewritten to the new paths with `replace` on load.

4. **nginx falls back to `index.html`** for the funnyapp server block (`try_files $uri $uri/ /index.html`), while `/assets/` misses stay 404 so a stale chunk never gets HTML.

## Consequences

- Positive: bookmarkable pages, working Back/forward, reload keeps the page, readable share links.
- Negative: the nginx change lives only on the server (not in the repo); a server rebuild must reapply it. Documented here and in the plan.
- The URL scheme is now public (shared links). Changing it later needs redirects for the old paths, as done here for `?v=`/`?l=`.

## Alternatives Considered

- **Hash routing (`/#/library`)**: no nginx change, but ugly URLs and not what the owner asked for. Rejected.
- **Keep `/` as the feed and redirect to `/explore`**: one extra redirect on every visit for no gain. Rejected by the owner.
