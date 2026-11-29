# Plan: Path-Based URLs (webapp)

**Date:** 2026-11-29 · **ADR:** [ADR-0041](../adr/0041-url-routing.md) · **Size:** Medium (frontend only + one nginx line)

## Goal

The address bar names what is on screen (page, collection, admin tab, video), Back/forward and reload work, share links use paths. Old `?v=` / `?l=` links keep working.

## Tasks

| ID | Task | Files |
|---|---|---|
| UR-1 | `utils/routes.js`: path ↔ nav mapping (parse + build, admin tab slugs, legacy query rewrite) + unit tests | `src/utils/routes.js` |
| UR-2 | `AppShell` derives `activeNav` from `useLocation`, all nav actions `navigate()`; `/v/:id` deep link on load and on Back/forward (POP); `?c=` opens comments | `AppShell.jsx` |
| UR-3 | Feed reports the visible video (`onActiveVideoChange`), shell replaces URL with `/v/<id>` | `VideoSwiper.jsx`, `VideoFeed.jsx` |
| UR-4 | Library collection, Admin tab, Donate tab controlled by the URL | `LibraryView.jsx`, `AdminView.jsx`, `DonatePage.jsx` |
| UR-5 | Share links → `/v/<id>`, `/library/<id>`; magic-link handler uses `navigate` | `VideoSwiper.jsx`, `LibraryView.jsx`, `MagicLinkHandler.jsx` |
| UR-6 | Tests (shell routing, back/forward, legacy links), vitest + lint + build green | `__tests__/` |
| UR-7 | Prod nginx: `try_files $uri $uri/ /index.html` + `/assets/` 404 (backup, `nginx -t`, reload, owner sees diff first); deploy; smoke `/explore`, `/v/<id>`, reload | server only |

## Risks

- nginx change is outside the repo: reapply on server rebuild (ADR-0041).
- Feed URL replace on every swipe must not remount the feed: deep link only on initial load / POP.
