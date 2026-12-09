package com.canhlabs.funnyapp.service.aichat;

import java.time.OffsetDateTime;

/** Snapshot of a user's AI chat availability and daily quota. */
public record QuotaStatus(boolean enabled, boolean exempt, int limit, int used, int remaining,
                          OffsetDateTime resetsAt) {
}
