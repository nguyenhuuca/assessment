package com.canhlabs.funnyapp.service.suggestion;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** User video suggestions: {@code app.video-suggestion.*}. */
@Getter
@Setter
@Configuration
@ConfigurationProperties("app.video-suggestion")
public class VideoSuggestionProperties {
    /** Max suggestions per user in any rolling 24 hours. */
    private int dailyLimit = 5;
}
