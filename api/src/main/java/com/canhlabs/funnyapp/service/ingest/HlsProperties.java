package com.canhlabs.funnyapp.service.ingest;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/** HLS transcoding (ADR-0031): {@code app.hls.*}. */
@Getter
@Setter
@Configuration
@ConfigurationProperties("app.hls")
public class HlsProperties {
    /** Free space that must remain on the video-cache store after the source size (BR-6). */
    private long minFreeDiskBytes = 1024L * 1024 * 1024;
    /** Longest a single ffmpeg run may take before it is killed (BR-7). */
    private Duration timeout = Duration.ofMinutes(10);
}
