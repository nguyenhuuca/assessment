package com.canhlabs.funnyapp.service.user;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Settings bound from {@code app.auth.*}. */
@Getter
@Setter
@Configuration
@ConfigurationProperties("app.auth")
public class AuthProperties {
    private boolean passwordLoginEnabled = true;
}
