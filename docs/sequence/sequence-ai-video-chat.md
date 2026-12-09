# Sequence Diagrams: AI Video Chat

- **PRD:** [PRD-ai-video-chat](../prd/PRD-ai-video-chat.md)
- **ADR:** [0044-ai-video-chat-pgvector](../adr/0044-ai-video-chat-pgvector.md)
- **Spec:** [spec-ai-video-chat](../specs/spec-ai-video-chat.md)
- **Status:** Draft (2026-12-08)

Class names below are the planned ones from the spec (`AiChatController`, `AiChatServiceImpl`, `AiChatQuotaService`, `VideoEmbeddingService`, `OpenAiClient`); existing classes keep their real names.

## 1. Ask for videos (happy path, streamed)

A signed-in user sends a message; the server checks limits, retrieves candidates with pgvector, streams the model's answer and ends with up to 5 playable video cards.

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant FE as Browser (AiChatPanel.jsx + api/aiChat.js via sseStream.js)
    participant NG as nginx (/api/, chat path excluded from limit_conn)
    participant F as JWTAuthenticationFilter
    participant API as AiChatController
    participant S as AiChatServiceImpl
    participant Q as AiChatQuotaService
    participant E as VideoEmbeddingService
    participant DB as PostgreSQL (video_embeddings, video_sources, ai_chat_usage)
    participant OA as OpenAI (embeddings + chat, stream)

    U->>FE: types "video hài ngắn về mèo", Enter
    FE->>NG: POST /api/v1/funny-app/ai-chat/messages {message, history} (Authorization)
    NG->>F: proxy (127.0.0.1:8081)
    F->>API: authenticated (JWT, credentials version ok)
    API->>S: chat(user, request) — returns SseEmitter
    S->>S: validate (Rule 8), enabled + month cost < cap (Rule 6), per-user lock (Rule 7)
    S->>Q: checkQuota(user) (Rules 4–5)
    Q->>DB: SELECT messages FROM ai_chat_usage WHERE user_id=? AND usage_date=today_VN
    DB-->>Q: used=3
    Q-->>S: allowed, remaining=17
    S->>OA: POST /v1/embeddings (last 2 user messages)
    OA-->>S: vector[1536] + usage
    S->>E: nearest(vector, k=10)
    E->>DB: SELECT v.* FROM video_embeddings e JOIN video_sources v … WHERE PUBLISHED AND NOT HIDDEN ORDER BY e.embedding <=> ? LIMIT 10
    DB-->>E: 10 candidates (HNSW, < 50 ms)
    E-->>S: candidates
    S->>OA: POST /v1/chat/completions (stream: system rules + candidates data block + history + message)
    loop each streamed chunk until "<<VIDEOS>>"
        OA-->>S: text delta
        S-->>FE: event: delta {"text": "..."}
        FE-->>U: text appears
    end
    OA-->>S: "<<VIDEOS>>[48,12,7]" + usage
    S->>S: keep ids ∈ candidates, dedupe, ≤ 5 (Rule 2)
    S->>DB: reload chosen videos (Rule 3 re-check)
    DB-->>S: still PUBLISHED / not HIDDEN
    S-->>FE: event: videos {"items": [VideoDto…]}
    S->>Q: record(user, +1 message, tokens, cost)
    Q->>DB: INSERT … ON CONFLICT (user_id, usage_date) DO UPDATE SET messages = messages + 1, …
    S-->>FE: event: done {"remaining": 16, "resetsAt": "…+07:00"}
    S->>S: release per-user lock, log "AI_CHAT message …"
    U->>FE: taps a video card
    FE->>API: POST /ai-chat/opened {videoId: 48} (fire and forget)
    FE-->>U: navigate /v/48
```

## 2. Refused before streaming (quota, cap, busy, invalid)

Limits are checked before any OpenAI call; refusals are plain JSON errors and do not count toward the quota.

```mermaid
sequenceDiagram
    autonumber
    participant FE as Browser (AiChatPanel.jsx)
    participant API as AiChatController
    participant S as AiChatServiceImpl
    participant Q as AiChatQuotaService
    participant DB as PostgreSQL

    FE->>API: POST /ai-chat/messages
    API->>S: chat(user, request)
    alt message blank / > 2,000 chars / history > 6
        S-->>FE: 400 error.aiChat.messageInvalid
    else feature off or month cost ≥ cap, or 8 streams running
        S-->>FE: 503 error.aiChat.disabled
    else another stream of this user running
        S-->>FE: 409 error.aiChat.busy
    else quota used (role USER)
        S->>Q: checkQuota(user)
        Q->>DB: SELECT messages … today_VN
        DB-->>Q: 20
        Q-->>S: exhausted, resetsAt 00:00+07:00
        S-->>FE: 429 error.aiChat.dailyLimit {resetsAt}
    end
    FE-->>FE: show error message (vi/en), refetch ['aiChat','quota']
```

## 3. Upstream failure and client abort

OpenAI errors before the first token are a 502/504 and are not counted; after streaming started they become an SSE `error` event. Closing the panel cancels the OpenAI request.

```mermaid
sequenceDiagram
    autonumber
    participant FE as Browser (AbortController)
    participant S as AiChatServiceImpl (SseEmitter callbacks)
    participant OA as OpenAI
    participant Q as AiChatQuotaService

    FE->>S: POST /ai-chat/messages (stream opened)
    S->>OA: chat completion (stream)
    alt OpenAI 5xx / 429 / no first token in 20 s
        OA-->>S: error / timeout
        S-->>FE: 502 error.aiChat.upstream or 504 error.aiChat.timeout (not counted)
    else error after first delta
        OA-->>S: partial deltas, then connection error
        S-->>FE: event: error {"code":"error.aiChat.upstream"}
        S->>Q: record(user, +1, tokens so far)
    else user closes the panel
        FE->>FE: controller.abort()
        FE--xS: connection closed
        S->>OA: cancel stream (emitter onCompletion/onError)
        S->>Q: record(user, +1 if a delta was sent, tokens so far)
    end
    S->>S: release per-user lock (finally)
```

## 4. Keep embeddings in sync after a catalog change

Every catalog write path already calls `FeedCache.invalidate()` after commit. Its listeners get no video ids, so a new listener triggers a debounced sweep that re-embeds only the rows whose text hash or model changed.

```mermaid
sequenceDiagram
    autonumber
    actor A as Admin
    participant AV as AdminVideoServiceImpl (updateStatus, updateDetails, updateVisibility, deleteVideo)
    participant DB as PostgreSQL
    participant FC as FeedCache (AfterCommit invalidate + onInvalidate listeners)
    participant E as VideoEmbeddingService (debounced sweep)
    participant SS as VideoSummaryService
    participant IMG as Image host (app.image-url)
    participant OA as OpenAI (vision + embeddings)

    A->>AV: change title / hide / delete video 48
    AV->>DB: UPDATE or DELETE video_sources (transaction)
    DB-->>AV: commit
    AV->>FC: invalidate() after commit
    FC->>E: onInvalidate, scheduleSweep() 5 s debounce
    Note over DB: hard delete removes the video_embeddings and video_ai_summaries rows (ON DELETE CASCADE)
    E->>SS: syncMissing(50)
    SS->>DB: SELECT videos with no summary, other vision model, or another thumbnail_path (LIMIT 50)
    DB-->>SS: [48]
    SS->>IMG: GET thumbnail (https, same host only, no redirect, image ≤ 2 MB)
    IMG-->>SS: image/jpeg
    SS->>OA: POST /v1/chat/completions (gpt-4o-mini, title + image data URL, detail low)
    OA-->>SS: short Vietnamese description + keywords + usage
    SS->>DB: UPSERT video_ai_summaries (summary ≤ 600 chars, model, thumbnail_ref) + cost (user_id = 0)
    E->>DB: SELECT videos with no embedding, changed text hash, or other model (LIMIT 50)
    DB-->>E: [48]
    E->>OA: POST /v1/embeddings (title + newline + desc + newline + summary)
    OA-->>E: vector[1536] + usage
    E->>DB: UPSERT video_embeddings (model, dimensions, text_hash, embedding)
    E->>DB: add cost to ai_chat_usage (user_id = 0, today)
    Note over E: hidden or unpublished rows keep their vector, retrieval filters them (Rule 2)
```

## 5. Backfill job and admin re-index

The scheduled job fills missing or stale embeddings in small batches; admins can queue all videos or one.

```mermaid
sequenceDiagram
    autonumber
    participant J as DynamicJobScheduler (job ai-chat-embedding-sync, every 30 min)
    actor A as Admin
    participant AC as AdminAiChatController
    participant E as VideoEmbeddingService
    participant DB as PostgreSQL
    participant OA as OpenAI embeddings

    alt scheduled run
        J->>E: syncBatch(limit 50): thumbnail summaries first (diagram 4), then embeddings
    else admin re-index
        A->>AC: POST /admin/ai-chat/reindex {videoId?}
        AC->>E: enqueue(all or one) — 202 {queued}; one video also drops its summary and embedding
    end
    E->>DB: SELECT videos with no embedding, or text_hash/model differing (LIMIT 50)
    DB-->>E: rows
    loop each row (≤ 2 calls per second)
        E->>OA: POST /v1/embeddings
        OA-->>E: vector + usage
        E->>DB: UPSERT video_embeddings
    end
    E->>DB: record job_run + usage (user_id = 0)
```
