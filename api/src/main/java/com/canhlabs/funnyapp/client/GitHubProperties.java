package com.canhlabs.funnyapp.client;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** GitHub issue creation for in-app reports: {@code app.github.*}. */
@Getter
@Setter
@Configuration
@ConfigurationProperties("app.github")
public class GitHubProperties {
    private String token = "";
    private String owner = "nguyenhuuca";
    private String repo = "assessment";
    /** Shared secret of the repo webhook (ADR-0026 D7); blank turns the endpoint off. */
    private String webhookSecret = "";

    public boolean isConfigured() {
        return token != null && !token.isBlank();
    }

    public boolean isWebhookConfigured() {
        return webhookSecret != null && !webhookSecret.isBlank();
    }
}
