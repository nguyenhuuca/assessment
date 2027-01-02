package com.canhlabs.funnyapp.service.backup;


import java.util.function.ToIntFunction;

/** Backup schedule tier with its retention count. */
public enum BackupTier {
    DAILY("daily", BackupProperties.Retention::getDaily),
    WEEKLY("weekly", BackupProperties.Retention::getWeekly),
    MONTHLY("monthly", BackupProperties.Retention::getMonthly);

    private final String id;
    private final ToIntFunction<BackupProperties.Retention> retention;

    BackupTier(String id, ToIntFunction<BackupProperties.Retention> retention) {
        this.id = id;
        this.retention = retention;
    }

    public String id() {
        return id;
    }

    public int retention(BackupProperties backup) {
        return retention.applyAsInt(backup.getRetention());
    }
}
