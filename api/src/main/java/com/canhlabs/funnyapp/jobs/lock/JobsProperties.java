package com.canhlabs.funnyapp.jobs.lock;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/** Scheduled jobs: {@code app.jobs.*}. */
@Getter
@Setter
@Configuration
@ConfigurationProperties("app.jobs")
public class JobsProperties {
    private Lock lock = new Lock();

    /** Cluster-wide job lock (ADR-0050): {@code app.jobs.lock.*}. */
    @Getter
    @Setter
    public static class Lock {
        /** How long a taken lock stays valid without renewal; at least 30 seconds. */
        private Duration lease = Duration.ofMinutes(5);
        /** How often a running job renews its lease; shorter than the lease. */
        private Duration renewInterval = Duration.ofSeconds(100);
    }
}
