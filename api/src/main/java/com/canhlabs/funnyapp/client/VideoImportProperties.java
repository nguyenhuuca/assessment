package com.canhlabs.funnyapp.client;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/** Admin video import (ADR-0019): {@code app.video-import.*}. */
@Getter
@Setter
@Configuration
@ConfigurationProperties("app.video-import")
public class VideoImportProperties {
    private boolean enabled = false;
    private String ytDlpPath = "yt-dlp";
    private String workDir = "/opt/data/imports";
    private int maxConcurrent = 1;
    private String maxFileSize = "1G";
    private Duration downloadTimeout = Duration.ofMinutes(30);
    private Duration metadataTimeout = Duration.ofSeconds(60);
    private long minFreeDiskBytes = 2L * 1024 * 1024 * 1024;
    private String cookiesPath = "";
    private int bulkMax = 20;
}
