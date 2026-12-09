package com.canhlabs.funnyapp.repo;

import com.canhlabs.funnyapp.entity.AiChatUsage;
import com.canhlabs.funnyapp.entity.AiChatUsageId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Optional;

public interface AiChatUsageRepository extends JpaRepository<AiChatUsage, AiChatUsageId> {

    /** Adds one chat call to the user's day row, creating it on first use (atomic, no read-modify-write). */
    @Modifying
    @Transactional
    @Query(value = """
            INSERT INTO ai_chat_usage (user_id, usage_date, messages, input_tokens, output_tokens, cost_micro_usd, updated_at)
            VALUES (:userId, :day, :messages, :inTokens, :outTokens, :cost, now())
            ON CONFLICT (user_id, usage_date) DO UPDATE
               SET messages = ai_chat_usage.messages + EXCLUDED.messages,
                   input_tokens = ai_chat_usage.input_tokens + EXCLUDED.input_tokens,
                   output_tokens = ai_chat_usage.output_tokens + EXCLUDED.output_tokens,
                   cost_micro_usd = ai_chat_usage.cost_micro_usd + EXCLUDED.cost_micro_usd,
                   updated_at = now()
            """, nativeQuery = true)
    int increment(@Param("userId") Long userId, @Param("day") LocalDate day, @Param("messages") int messages,
                  @Param("inTokens") long inTokens, @Param("outTokens") long outTokens, @Param("cost") long cost);

    @Query(value = "SELECT * FROM ai_chat_usage WHERE user_id = :userId AND usage_date = :day", nativeQuery = true)
    Optional<AiChatUsage> findByUserAndDate(@Param("userId") Long userId, @Param("day") LocalDate day);

    /** Cost of all users (and the system row) from {@code fromDate} on. */
    @Query(value = "SELECT COALESCE(SUM(cost_micro_usd), 0) FROM ai_chat_usage WHERE usage_date >= :fromDate",
            nativeQuery = true)
    long monthCostMicroUsd(@Param("fromDate") LocalDate fromDate);
}
