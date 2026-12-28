package com.canhlabs.funnyapp.config;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;

/**
 * Using to load all the properties when start application
 * Can autowire this class in class that register to Spring Application Context
 */
@Getter
@Setter
@Configuration
@ConfigurationProperties("app")
@Slf4j
public class AppProperties {

    private Long tokenExpired;
    private String jwtSecretKey;
    private String googleApiKey;
    // query condition
    private String googlePart;
    private String gptKey;
    /**
     * @deprecated no longer drives behaviour; replaced by {@code app.auth.password-login-enabled}.
     * Kept (nullable) only to detect the old key and log a deprecation warning.
     */
    @Deprecated
    private Boolean usePasswordless;
    private String domain;
    private String inviteTemplate;
    private String chatGptUrl;
    private String youtubeUrl;
    private String googleCredentialPath;
    private String imageUrl;
    private String mainDomain;
    private String imageStoragePath;
    private boolean subscriptionStatusEnabled;
    private EmailSetting emailSetting = new EmailSetting();
    private Auth auth = new Auth();
    private VideoImport videoImport = new VideoImport();
    private GoogleOauth googleOauth = new GoogleOauth();
    private Github github = new Github();
    private Payment payment = new Payment();
    private VideoSuggestion videoSuggestion = new VideoSuggestion();
    private WatchHistory watchHistory = new WatchHistory();
    private Hls hls = new Hls();
    private Backup backup = new Backup();
    private AiChat aiChat = new AiChat();
    private Warmup warmup = new Warmup();
    private Jobs jobs = new Jobs();

    @PostConstruct
    void warnDeprecatedKeys() {
        if (usePasswordless != null) {
            log.warn("'app.use-password-less' is deprecated and ignored; use 'app.auth.password-login-enabled' (magic link is always enabled)");
        }
    }

    /** Kill switch for the password endpoints only; magic link login is always on. */
    public boolean isPasswordLoginEnabled() {
        return auth != null && auth.isPasswordLoginEnabled();
    }

    /** Admin video import (ADR-0019): {@code app.video-import.*}. */
    @Getter
    @Setter
    public static class VideoImport {
        private boolean enabled = false;
        private String ytDlpPath = "yt-dlp";
        private String workDir = "/opt/data/imports";
        private int maxConcurrent = 1;
        private String maxFileSize = "1G";
        private Duration downloadTimeout = Duration.ofMinutes(30);
        private Duration metadataTimeout = Duration.ofSeconds(60);
        private long minFreeDiskBytes = 2L * 1024 * 1024 * 1024;
        private String cookiesPath = "";
        private int bulkMax = 20;
    }

    /** Scheduled jobs: {@code app.jobs.*}. */
    @Getter
    @Setter
    public static class Jobs {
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

    /** Database backup to Google Drive: {@code app.backup.*}. */
    @Getter
    @Setter
    public static class Backup {
        private boolean enabled = false;
        private String folderId = "";
        private String pgDumpPath = "pg_dump";
        private String workDir = "/opt/data/backups";
        private Duration timeout = Duration.ofMinutes(10);
        private String alertEmail = "";
        private Retention retention = new Retention();

        /** Number of backups kept per tier. */
        @Getter
        @Setter
        public static class Retention {
            private int daily = 7;
            private int weekly = 4;
            private int monthly = 12;
        }
    }

    /** AI Video Chat (ADR-0044): {@code app.ai-chat.*}. */
    @Getter
    @Setter
    public static class AiChat {
        private boolean enabled = false;
        private String chatModel = "gpt-4o-mini";
        private String embeddingModel = "text-embedding-3-small";
        /** Model that describes thumbnails; its summary joins the embedded text. */
        private String visionModel = "gpt-4o-mini";
        /** Writes AI thumbnail summaries in the embedding sweep. */
        private boolean summaryEnabled = true;
        /** Kill switch for the admin analytics tools in the chat (ADR-0045). */
        private boolean analyticsEnabled = true;
        /** Kill switch for the search_help tool in the chat (ADR-0045 amendment). */
        private boolean helpEnabled = true;
        /** Cosine distance above which a help chunk is not returned. */
        private double helpMaxDistance = 0.6;
        private int dimensions = 1536;
        private int topK = 10;
        private int maxSuggestions = 5;
        private int dailyLimit = 20;
        private int monthlyBudgetUsd = 10;
        private int maxStreams = 8;
        private Duration firstTokenTimeout = Duration.ofSeconds(20);
        private Duration totalTimeout = Duration.ofSeconds(60);
        private Price price = new Price();

        /** USD per 1M tokens, used for the cost estimate. */
        @Getter
        @Setter
        public static class Price {
            private double chatInput = 0.15;
            private double chatOutput = 0.60;
            private double embedding = 0.02;
        }
    }

    /** User video suggestions: {@code app.video-suggestion.*}. */
    @Getter
    @Setter
    public static class VideoSuggestion {
        /** Max suggestions per user in any rolling 24 hours. */
        private int dailyLimit = 5;
    }

    /** Watch history (ADR-0021): {@code app.watch-history.*}. */
    @Getter
    @Setter
    public static class WatchHistory {
        /** Entries kept per user; the oldest are evicted on write. */
        private int maxEntries = 500;
    }

    /** Start-up warm-up before Tomcat opens its port: {@code app.warmup.*}. */
    @Getter
    @Setter
    public static class Warmup {
        private boolean enabled = true;
        /** Time budget for the whole warm-up. */
        private Duration maxDuration = Duration.ofSeconds(20);
        /** Repeat rounds of the read calls after the first pass. */
        private int rounds = 50;
    }

    /** HLS transcoding (ADR-0031): {@code app.hls.*}. */
    @Getter
    @Setter
    public static class Hls {
        /** Free space that must remain on the video-cache store after the source size (BR-6). */
        private long minFreeDiskBytes = 1024L * 1024 * 1024;
        /** Longest a single ffmpeg run may take before it is killed (BR-7). */
        private Duration timeout = Duration.ofMinutes(10);
    }

    /** OAuth user credential of the Drive folder owner, used only for uploads (ADR-0019 D2). */
    @Getter
    @Setter
    public static class GoogleOauth {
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

    /**
     * Bank-transfer payments (ADR-0037, ADR-0038): {@code app.payment.*}. The receiving account and business rules are
     * vendor-neutral; each provider adapter has its own nested block ({@code app.payment.sepay.*}).
     */
    @Getter
    @Setter
    public static class Payment {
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

    /** GitHub issue creation for in-app reports: {@code app.github.*}. */
    @Getter
    @Setter
    public static class Github {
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

    @Getter
    @Setter
    public static class Auth {
        private boolean passwordLoginEnabled = true;
    }


    @Getter
    @Setter
    public static class EmailSetting {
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

}

