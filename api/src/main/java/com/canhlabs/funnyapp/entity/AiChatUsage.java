package com.canhlabs.funnyapp.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** AI chat usage per user and day (ADR-0044). Written only by the atomic upsert in AiChatUsageRepository. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "ai_chat_usage")
public class AiChatUsage {

    @EmbeddedId
    private AiChatUsageId id;

    @Column(name = "messages", nullable = false)
    private int messages;

    @Column(name = "input_tokens", nullable = false)
    private long inputTokens;

    @Column(name = "output_tokens", nullable = false)
    private long outputTokens;

    @Column(name = "cost_micro_usd", nullable = false)
    private long costMicroUsd;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
