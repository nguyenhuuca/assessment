package com.canhlabs.funnyapp.service.backup;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BackupTierTest {

    @Test
    void idsAreLowerCase() {
        assertThat(BackupTier.DAILY.id()).isEqualTo("daily");
        assertThat(BackupTier.WEEKLY.id()).isEqualTo("weekly");
        assertThat(BackupTier.MONTHLY.id()).isEqualTo("monthly");
    }

    @Test
    void retentionComesFromConfig() {
        BackupProperties backup = new BackupProperties();
        backup.getRetention().setDaily(1);
        backup.getRetention().setWeekly(2);
        backup.getRetention().setMonthly(3);

        assertThat(BackupTier.DAILY.retention(backup)).isEqualTo(1);
        assertThat(BackupTier.WEEKLY.retention(backup)).isEqualTo(2);
        assertThat(BackupTier.MONTHLY.retention(backup)).isEqualTo(3);
    }

    @Test
    void defaultRetention() {
        BackupProperties backup = new BackupProperties();

        assertThat(BackupTier.DAILY.retention(backup)).isEqualTo(7);
        assertThat(BackupTier.WEEKLY.retention(backup)).isEqualTo(4);
        assertThat(BackupTier.MONTHLY.retention(backup)).isEqualTo(12);
    }
}
