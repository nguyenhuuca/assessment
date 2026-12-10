# Sequence Diagrams: AI Admin Analytics

- **PRD:** [PRD-ai-admin-analytics](../prd/PRD-ai-admin-analytics.md)
- **ADR:** [0045-ai-analytics-read-only-tools](../adr/0045-ai-analytics-read-only-tools.md)
- **Spec:** [spec-ai-admin-analytics](../specs/spec-ai-admin-analytics.md)
- **Status:** Draft

## 1. Admin asks an analytics question (one tool round)

The admin path keeps today's retrieval, then offers the read-only tools. The model calls `revenue`; the server re-checks the role, validates, queries, audits and streams the next round.

```mermaid
sequenceDiagram
    autonumber
    actor A as Admin
    participant FE as AiChatPanel + useAiChat (sseStream.js)
    participant API as AiChatController
    participant S as AiChatServiceImpl
    participant T as AdminAnalyticsTools
    participant DB as PostgreSQL
    participant OA as OpenAI (chat, stream, tools)

    A->>FE: "doanh thu donation tháng này?"
    FE->>API: POST /ai-chat/messages (JWT)
    API->>S: stream(user, request) — flag, quota, lock as today
    S->>OA: embeddings (last 2 user messages)
    S->>DB: nearest 10 candidates (pgvector)
    Note over S: role ADMIN/SUPER_ADMIN → add analytics note (today = 2026-12-10, Asia/Ho_Chi_Minh) and tools catalogue
    S->>OA: chat stream (messages + tools, tool_choice auto)
    OA-->>S: delta.tool_calls[0] revenue {"from":"2026-12-01","to":"2026-12-10","type":"DONATION"}
    OA-->>S: finish_reason tool_calls + usage
    S-->>FE: SSE status {"tool":"revenue"}
    S->>T: run(user, call)
    T->>T: role re-check, parse + validate (range ≤ 366 d)
    T->>DB: SELECT sum(paid_amount), count(*) … WHERE paid_at in range GROUP BY bucket (timeout 2 s)
    DB-->>T: aggregates
    T->>T: audit line ai.analytics + counter
    T-->>S: {"from","to","zone","total":…, "buckets":[…]}
    S->>OA: chat stream (+ assistant tool_calls + tool message)
    OA-->>S: text deltas … <<VIDEOS>>[]
    S-->>FE: SSE delta (answer with a small table)
    S-->>FE: SSE videos {items: []}
    S->>DB: add token cost of both rounds to ai_chat_usage
    S-->>FE: SSE done
    FE-->>A: answer + table (plain-text cells)
```

## 2. Non-admin asks an analytics question

No tools are sent, so the model cannot fetch data; the current RAG path answers.

```mermaid
sequenceDiagram
    autonumber
    actor U as User (chat flag on)
    participant FE as AiChatPanel
    participant S as AiChatServiceImpl
    participant OA as OpenAI

    U->>FE: "doanh thu tháng này?"
    FE->>S: POST /ai-chat/messages
    Note over S: role USER → no tools, no analytics note (Rule 1)
    S->>OA: chat stream (messages + candidates only)
    OA-->>S: "Mình chỉ giúp tìm video…" <<VIDEOS>>[]
    S-->>FE: SSE delta, videos [], done
    Note over S: if a tool_calls chunk ever arrives, it is dropped and logged ok=false (EC-1)
```

## 3. Tool loop cap and bad arguments

```mermaid
sequenceDiagram
    autonumber
    participant S as AiChatServiceImpl
    participant T as AdminAnalyticsTools
    participant OA as OpenAI

    S->>OA: round 1 (tools, auto)
    OA-->>S: tool_calls: top_videos {"from":"2026-13-01"}
    S->>T: run
    T-->>S: {"error":"invalid_date"} (no query)
    S->>OA: round 2 (tools, auto)
    OA-->>S: tool_calls: top_videos {…valid…}, user_stats {…}, revenue {…}
    S->>T: run ×3 (total calls = 4 = cap)
    T-->>S: results
    S->>OA: round 3 (tool_choice none)
    OA-->>S: final answer text
    Note over S: never more than 4 tool calls or 3 rounds per message (Rule 4)
```

## 4. Client abort during a tool round

```mermaid
sequenceDiagram
    autonumber
    participant FE as AiChatPanel
    participant S as AiChatServiceImpl (SseEmitter callbacks)
    participant T as AdminAnalyticsTools
    participant DB as PostgreSQL

    S->>T: run(revenue)
    T->>DB: query (≤ 2 s)
    FE--xS: panel closed (emitter completion / error)
    S->>S: StreamControl.cancel()
    DB-->>T: result
    T-->>S: result
    Note over S: loop sees cancel, sends no next round, records usage of finished rounds, releases the lock
```
