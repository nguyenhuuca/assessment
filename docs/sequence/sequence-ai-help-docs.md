# Sequence Diagrams: AI Help Docs

- **PRD:** [PRD-ai-help-docs](../prd/PRD-ai-help-docs.md)
- **ADR:** [0044](../adr/0044-ai-video-chat-pgvector.md), [0045 amendment](../adr/0045-ai-analytics-read-only-tools.md)
- **Spec:** — (design in the plan)
- **Status:** Draft

## 1. Sync help chunks (startup and scheduled job)

```mermaid
sequenceDiagram
    autonumber
    participant APP as App start (ApplicationReady) / job ai-chat-embedding-sync
    participant HS as HelpDocsService
    participant CP as Classpath help/*.md (packaged from docs/help)
    participant DB as PostgreSQL (help_chunks)
    participant OA as OpenAI embeddings

    APP->>HS: syncHelp() (virtual thread, never blocks startup)
    HS->>CP: read every help/*.md
    HS->>HS: parse front matter (title, audience), split by ##/### into chunks ≤ ~1,500 chars, sha256 per chunk
    HS->>DB: SELECT source, heading, part, text_hash, model FROM help_chunks
    loop each new or changed chunk (≤ 2 calls/s)
        HS->>OA: POST /v1/embeddings (title + heading path + text)
        OA-->>HS: vector[1536] + usage
        HS->>DB: UPSERT help_chunks
    end
    HS->>DB: DELETE chunks whose (source, heading, part) no longer exist
    HS->>DB: add cost to ai_chat_usage (user_id = 0)
```

## 2. A user asks how a feature works

```mermaid
sequenceDiagram
    autonumber
    actor U as User (chat flag on)
    participant FE as AiChatPanel
    participant S as AiChatServiceImpl
    participant OA as OpenAI (chat, stream, tools)
    participant HT as HelpSearchTool
    participant DB as PostgreSQL (help_chunks)

    U->>FE: "Làm sao để lưu video vào bộ sưu tập?"
    FE->>S: POST /ai-chat/messages
    S->>OA: chat stream (video candidates + tools: [search_help])
    OA-->>S: tool_calls search_help {"query":"lưu video vào bộ sưu tập"}
    S-->>FE: SSE status {"tool":"search_help"}
    S->>HT: run(user, args)
    HT->>OA: embeddings(query)
    HT->>DB: nearest 5 WHERE audience IN ('all') AND distance < floor
    DB-->>HT: chunks (title, heading, text)
    HT-->>S: {"results":[{"section":"Thư viện › Bộ sưu tập","text":"…"}]}
    S->>S: candidate block → compact (id + title only) for the next rounds (HD-F2)
    S->>OA: chat stream (compact candidates + tool result)
    OA-->>S: steps + "Nguồn: Funny App" <<VIDEOS>>[]
    S-->>FE: SSE delta, videos [], done
```

After a `search_help` call, rounds 2–3 send the candidate block with only `id` and `title` per video (no description or thumbnail summary). A help answer rarely recommends a video, and the full block was most of the ~8k input tokens. The ids stay, so `<<VIDEOS>>[...]` is still checked against the same candidate set. Rounds with only analytics tools keep the full block.

## 3. Admin asks about a workflow

Same as diagram 2, but the audience filter is `IN ('all','admin')` and the admin also has the analytics tools; the model may call `search_help` and an analytics tool in the same turn (cap of 4 calls, 3 rounds).

```mermaid
sequenceDiagram
    autonumber
    actor A as Admin
    participant S as AiChatServiceImpl
    participant HT as HelpSearchTool
    participant T as AdminAnalyticsTools
    participant OA as OpenAI

    A->>S: "Đối soát SePay chạy thế nào, tháng này có giao dịch chưa khớp không?"
    S->>OA: round 1 (tools: search_help + 10 analytics)
    OA-->>S: search_help {"query":"đối soát SePay"}, order_stats {"from":"2026-12-01","to":"2026-12-10"}
    S->>HT: run (audience all + admin)
    S->>T: run (role re-check)
    S->>S: candidate block → compact (a search_help call happened)
    S->>OA: round 2 (compact candidates + both results)
    OA-->>S: workflow steps + unmatched count, citing the section
```
