package com.canhlabs.funnyapp.startup;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/** Start-up warm-up before Tomcat opens its port: {@code app.warmup.*}. */
@Getter
@Setter
@Configuration
@ConfigurationProperties("app.warmup")
public class WarmupProperties {
    private boolean enabled = true;
    /** Time budget for the whole warm-up. */
    private Duration maxDuration = Duration.ofSeconds(20);
    /** Repeat rounds of the read calls after the first pass. */
    private int rounds = 50;
}
