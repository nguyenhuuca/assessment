package com.canhlabs.funnyapp.service.notification;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;
import java.util.List;

/** Settings bound from {@code app.email-setting.*}. */
@Getter
@Setter
@Configuration
@ConfigurationProperties("app.email-setting")
public class EmailSettingProperties {
    private boolean enablePreviewMode;
    private int percentage;
    private int maxDailyEmails;
    private String whitelist; // CSV format from env or YAML

    public List<String> getWhitelistAsList() {
        if (whitelist == null || whitelist.isBlank()) {
            return List.of();
        }
        return Arrays.stream(whitelist.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }
}
