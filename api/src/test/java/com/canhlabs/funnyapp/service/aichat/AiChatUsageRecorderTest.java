package com.canhlabs.funnyapp.service.aichat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AiChatUsageRecorderTest {

    private final AiChatQuotaService quota = mock(AiChatQuotaService.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final AiChatUsageRecorder recorder = new AiChatUsageRecorder(quota, meters);

    @Test
    void recordUsage_writesEmbeddingAndChatTokens() {
        recorder.recordUsage(7L, 11, true, 100, 20);

        verify(quota).recordEmbedding(7L, 11);
        verify(quota).record(7L, true, 100, 20);
    }

    @Test
    void recordUsage_nothingBilled_writesNothing() {
        recorder.recordUsage(7L, 0, false, 0, 0);

        verifyNoInteractions(quota);
    }

    @Test
    void recordUsage_swallowsWriteFailures() {
        doThrow(new IllegalStateException("db")).when(quota).recordEmbedding(anyLong(), anyInt());

        assertThatCode(() -> recorder.recordUsage(7L, 11, true, 1, 1)).doesNotThrowAnyException();
    }

    @Test
    void donePayload_carriesRemainingAndReset() {
        when(quota.snapshot(null)).thenReturn(new QuotaStatus(true, false, 20, 3, 17,
                OffsetDateTime.parse("2026-12-10T00:00:00+07:00")));

        assertThat(recorder.donePayload(null).toString())
                .isEqualTo("{remaining=17, resetsAt=2026-12-10T00:00:00+07:00}");
    }

    @Test
    void recordMetrics_skipsFirstTokenWhenNoTextWasSent() {
        recorder.recordMetrics("timeout", -1, 5_000_000);

        assertThat(meters.find("ai.chat.first_token").timer()).isNull();
        assertThat(meters.get("ai.chat.total").timer().count()).isEqualTo(1);
        assertThat(meters.get("ai.chat.requests").tag("outcome", "timeout").counter().count()).isEqualTo(1.0);
    }
}
