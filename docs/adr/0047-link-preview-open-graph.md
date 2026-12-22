# ADR-0047: Link Preview for Shared Video Links (Open Graph for Crawlers)

## Metadata

**Status:** Accepted · **Date:** 2026-12-22 · **Deciders:** nguyenhuuca · **Tags:** frontend, nginx, seo, sharing
**Related:** [ADR-0041](0041-url-routing.md) (path URLs, SPA fallback in nginx) · [ADR-0042](0042-nginx-serves-hls-segments.md) (nginx config is server-only) · **Supersedes:** N/A · **Superseded By:** N/A

**Tech Strategy:** ✅ Follows Golden Path. Spring Boot controller + nginx, no new component.

---

## Context

- A link such as `https://funnyapp.canh-labs.com/v/94` posted on Facebook (or Zalo, Telegram, Discord…) shows no image or title. Link-preview crawlers do not run JavaScript: nginx gives them the SPA `index.html`, which has only `<title>Funny Movies</title>` and no Open Graph tags.
- Every video already has a public poster image (`video_sources.thumbnail_path`, e.g. `https://images.canh-labs.com/<fileId>.jpg`), a title and an optional description.
- The web shell is served by nginx from static files; the JVM runs on the same 1-vCPU VM (load test Run 11: ceiling ≈ 240 req/s with writes).

## Decision Drivers

1. Facebook, Zalo and other preview crawlers get the video's title, description and image.
2. People opening the link get the SPA exactly as today: no extra JVM work per page view.
3. A dead JVM must not break the link: crawlers fall back to today's `index.html`.
4. Titles and descriptions are user-controlled: the HTML must be escaped (CWE-79).

## Considered Options

### Option 1: nginx routes crawler User-Agents of `/v/{id}` to a Spring HTML endpoint *(chosen)*

| Pros | Cons |
|------|------|
| Only crawlers reach the JVM (a few requests per share) | User-Agent list to maintain; an unknown crawler gets today's behaviour |
| SPA, PWA and asset hashes untouched | One more server-only nginx block (like ADR-0041/0042) |
| Falls back to `index.html` when the app is down | |

### Option 2: every `/v/*` request goes through Spring, which injects tags into `index.html`

| Pros | Cons |
|------|------|
| Works for any crawler | Every page view costs the JVM; the shell breaks when the JVM is down (Drivers 2, 3) |

### Option 3: pre-render a static `v/<id>/index.html` per video

| Pros | Cons |
|------|------|
| No JVM at request time | Must be regenerated on every deploy (asset hashes) and every title/visibility change |

### Option 4: a separate share URL (`/s/<id>`) that the Share button uses

| Pros | Cons |
|------|------|
| No User-Agent sniffing | People copy the address bar (`/v/<id>`), which still has no preview |

## Decision Outcome

**Option 1.**

### D1. Endpoint

`GET /v1/funny-app/link-preview/v/{id}` (public, in `WHITE_LIST_PATH`) returns `text/html; charset=UTF-8`:

- `og:type` `video.other`, `og:site_name` `Funny Movies`, `og:title` (video title), `og:description` (video description, or a default sentence when empty), `og:image` (`thumbnail_path`, else `https://images.canh-labs.com/<fileId>.jpg`, omitted when neither exists), `og:url` (`<app.domain>/v/{id}`), `twitter:card` `summary_large_image`, `<link rel="canonical">`, plus a plain link to the page. No redirect (a crawler following it would loop).
- Same visibility rule as `GET /video-stream/{id}`: hidden, unpublished or missing videos get `404` with the generic site tags, so a hidden video's title never leaks.
- Every value is HTML-escaped; title capped at 200 and description at 300 characters.
- `Cache-Control: public, max-age=600`.

### D2. nginx (server-only, `funnyapp.canh-labs.com` block)

```nginx
# http level (top of the site file)
map $http_user_agent $link_preview_bot {
    default 0;
    "~*(facebookexternalhit|facebookcatalog|meta-externalagent|Zalo|Twitterbot|TelegramBot|Discordbot|Slackbot|LinkedInBot|WhatsApp|Pinterest|SkypeUriPreview|redditbot|Embedly)" 1;
}

# server funnyapp.canh-labs.com, before location /
location ~ "^/v/(\d{1,18})/?$" {
    if ($link_preview_bot) {
        rewrite ^/v/(\d+)/?$ /__link-preview/$1 last;
    }
    try_files /index.html =404;
}

location ~ ^/__link-preview/(\d+)$ {
    internal;
    proxy_pass http://127.0.0.1:8081/v1/funny-app/link-preview/v/$1;
    proxy_set_header Host canh-labs.com;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto https;
    proxy_connect_timeout 2s;
    proxy_read_timeout 5s;
    proxy_intercept_errors on;
    error_page 502 503 504 = /index.html;
}
```

`if` holds only `rewrite … last`, one of the safe uses. Only `/v/{id}` is covered; other paths keep the SPA fallback.

## Consequences

- Positive: shared links show a large image card with title and description on Facebook, Zalo, Telegram, Discord, X.
- Positive: page views are unchanged; crawler traffic to the JVM is a few requests per share.
- Negative: Facebook does not play the video inside the feed (inline players are limited to platforms Facebook allows); the card opens `/v/{id}`.
- Negative: one more server-only nginx block to reapply on a VM rebuild; the exact block is in this ADR.
- Facebook caches a preview for days: after deploy, use the Sharing Debugger ("Scrape Again") for links already shared.
- Follow-up (not in scope): previews for `/library/{id}` and other pages, and a site-wide default `og:image` in `index.html`.
