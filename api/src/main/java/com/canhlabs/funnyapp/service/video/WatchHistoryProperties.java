package com.canhlabs.funnyapp.service.video;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Watch history (ADR-0021): {@code app.watch-history.*}. */
@Getter
@Setter
@Configuration
@ConfigurationProperties("app.watch-history")
public class WatchHistoryProperties {
    /** Entries kept per user; the oldest are evicted on write. */
    private int maxEntries = 500;
}
