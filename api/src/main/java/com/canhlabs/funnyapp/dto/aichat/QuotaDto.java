package com.canhlabs.funnyapp.dto.aichat;

import lombok.Builder;
import lombok.Getter;

/** Response of {@code GET /ai-chat/quota}. {@code resetsAt} is ISO-8601 with the +07:00 offset. */
@Getter
@Builder
public class QuotaDto {
    private final boolean enabled;
    private final boolean exempt;
    private final int limit;
    private final int used;
    private final int remaining;
    private final String resetsAt;
}
