package com.canhlabs.funnyapp.service.drive;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** OAuth user credential of the Drive folder owner, used only for uploads (ADR-0019 D2). */
@Getter
@Setter
@Configuration
@ConfigurationProperties("app.google-oauth")
public class GoogleOauthProperties {
    private String clientId = "";
    private String clientSecret = "";
    private String refreshToken = "";

    public boolean isConfigured() {
        return notBlank(clientId) && notBlank(clientSecret) && notBlank(refreshToken);
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
