package com.canhlabs.funnyapp.service.payment;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Bank-transfer payments (ADR-0037, ADR-0038): {@code app.payment.*}. The receiving account and business rules are
 * vendor-neutral; each provider adapter has its own nested block ({@code app.payment.sepay.*}).
 */
@Getter
@Setter
@Configuration
@ConfigurationProperties("app.payment")
public class PaymentProperties {
    /** Provider id used for new orders; every configured provider still accepts webhooks. */
    private String provider = "sepay";
    private String bankAccount = "";
    private String bankCode = "";
    private String accountName = "";
    private String codePrefix = "FM";
    private int orderTtlHours = 24;
    private long minDonation = 10000;
    private Sepay sepay = new Sepay();

    /** Orders can only be created once the receiving bank account is known. */
    public boolean isOrderingConfigured() {
        return bankAccount != null && !bankAccount.isBlank() && bankCode != null && !bankCode.isBlank();
    }

    /** SePay adapter settings: {@code app.payment.sepay.*}. Secrets default empty = webhook / API off. */
    @Getter
    @Setter
    public static class Sepay {
        private String webhookSecret = "";
        private String apiToken = "";
        /** SePay user API host: live https://userapi.sepay.vn, sandbox https://userapi-sandbox.sepay.vn. */
        private String apiBaseUrl = "https://userapi.sepay.vn";
        private String qrBaseUrl = "https://qr.sepay.vn/img";
        /** Comma-separated webhook source IPs; empty disables the allowlist. */
        private String allowedIps = "";

        public boolean isWebhookConfigured() {
            return webhookSecret != null && !webhookSecret.isBlank();
        }

        public boolean isApiConfigured() {
            return apiToken != null && !apiToken.isBlank();
        }
    }
}
