package com.canhlabs.funnyapp.service.backup;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/** Database backup to Google Drive: {@code app.backup.*}. */
@Getter
@Setter
@Configuration
@ConfigurationProperties("app.backup")
public class BackupProperties {
    private boolean enabled = false;
    private String folderId = "";
    private String pgDumpPath = "pg_dump";
    private String workDir = "/opt/data/backups";
    private Duration timeout = Duration.ofMinutes(10);
    private String alertEmail = "";
    private Retention retention = new Retention();

    /** Number of backups kept per tier. */
    @Getter
    @Setter
    public static class Retention {
        private int daily = 7;
        private int weekly = 4;
        private int monthly = 12;
    }
}
