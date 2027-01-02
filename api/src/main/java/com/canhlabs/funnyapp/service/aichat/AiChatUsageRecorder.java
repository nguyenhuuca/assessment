package com.canhlabs.funnyapp.service.aichat;

import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/** Quota accounting and metrics of one streamed answer. */
@Slf4j(topic = "com.canhlabs.funnyapp.service.aichat.AiChatServiceImpl")
@Component
class AiChatUsageRecorder {

    private final AiChatQuotaService quota;
    private final MeterRegistry meters;

    AiChatUsageRecorder(AiChatQuotaService quota, MeterRegistry meters) {
        this.quota = quota;
        this.meters = meters;
    }

    /** Never throws: a failed write is logged, the answer is already on its way. */
    void recordUsage(Long userId, int embeddingTokens, boolean countMessage, int inTok, int outTok) {
        try {
            if (embeddingTokens > 0) {
                quota.recordEmbedding(userId, embeddingTokens);
            }
            if (countMessage || inTok > 0 || outTok > 0) {
                quota.record(userId, countMessage, inTok, outTok);
            }
        } catch (RuntimeException e) {
            log.warn("AI_CHAT usage record failed: {}", e.getClass().getSimpleName());
        }
    }

    /** Body of the {@code done} event: the caller's remaining quota. */
    Map<String, Object> donePayload(UserDetailDto user) {
        var status = quota.snapshot(user);
        Map<String, Object> done = new LinkedHashMap<>();
        done.put("remaining", status.remaining());
        done.put("resetsAt", status.resetsAt().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        return done;
    }

    /** {@code firstTokenMs} is negative when no text was sent. */
    void recordMetrics(String outcome, long firstTokenMs, long totalNanos) {
        if (firstTokenMs >= 0) {
            Timer.builder("ai.chat.first_token").register(meters)
                    .record(Duration.ofMillis(firstTokenMs));
        }
        Timer.builder("ai.chat.total").register(meters).record(Duration.ofNanos(totalNanos));
        meters.counter("ai.chat.requests", "outcome", outcome).increment();
    }
}
