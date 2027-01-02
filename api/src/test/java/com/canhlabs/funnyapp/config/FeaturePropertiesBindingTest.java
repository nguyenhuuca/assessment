package com.canhlabs.funnyapp.config;

import com.canhlabs.funnyapp.client.GitHubProperties;
import com.canhlabs.funnyapp.client.VideoImportProperties;
import com.canhlabs.funnyapp.jobs.lock.JobsProperties;
import com.canhlabs.funnyapp.service.aichat.AiChatProperties;
import com.canhlabs.funnyapp.service.backup.BackupProperties;
import com.canhlabs.funnyapp.service.drive.GoogleOauthProperties;
import com.canhlabs.funnyapp.service.ingest.HlsProperties;
import com.canhlabs.funnyapp.service.notification.EmailSettingProperties;
import com.canhlabs.funnyapp.service.payment.PaymentProperties;
import com.canhlabs.funnyapp.service.suggestion.VideoSuggestionProperties;
import com.canhlabs.funnyapp.service.user.AuthProperties;
import com.canhlabs.funnyapp.service.video.WatchHistoryProperties;
import com.canhlabs.funnyapp.startup.WarmupProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Each feature class binds {@code app.<section>.*} under its own annotated prefix, so a wrong prefix fails here. */
class FeaturePropertiesBindingTest {

    private static final Binder BINDER = new Binder(new MapConfigurationPropertySource(Map.ofEntries(
            Map.entry("app.video-import.yt-dlp-path", "/bin/yt"),
            Map.entry("app.jobs.lock.lease", "2m"),
            Map.entry("app.jobs.regenerate-thumbnails", "true"),
            Map.entry("app.backup.retention.daily", "3"),
            Map.entry("app.ai-chat.price.chat-input", "1.5"),
            Map.entry("app.video-suggestion.daily-limit", "9"),
            Map.entry("app.watch-history.max-entries", "12"),
            Map.entry("app.warmup.rounds", "2"),
            Map.entry("app.hls.timeout", "3m"),
            Map.entry("app.google-oauth.client-id", "cid"),
            Map.entry("app.payment.sepay.qr-base-url", "https://qr.example"),
            Map.entry("app.github.owner", "someone"),
            Map.entry("app.auth.password-login-enabled", "false"),
            Map.entry("app.email-setting.whitelist", "a@x.com, b@x.com"))));

    /** Binds with the prefix declared on the class, not one repeated in the test. */
    private static <T> T bind(Class<T> type) {
        return BINDER.bind(type.getAnnotation(ConfigurationProperties.class).value(), type).get();
    }

    @Test
    void videoImport() {
        VideoImportProperties p = bind(VideoImportProperties.class);
        assertThat(p.getYtDlpPath()).isEqualTo("/bin/yt");
        assertThat(p.getBulkMax()).isEqualTo(20);
    }

    @Test
    void jobs() {
        JobsProperties p = bind(JobsProperties.class);
        assertThat(p.getLock().getLease()).isEqualTo(Duration.ofMinutes(2));
        assertThat(p.getLock().getRenewInterval()).isEqualTo(Duration.ofSeconds(100));
    }

    @Test
    void backup() {
        BackupProperties p = bind(BackupProperties.class);
        assertThat(p.getRetention().getDaily()).isEqualTo(3);
        assertThat(p.getPgDumpPath()).isEqualTo("pg_dump");
    }

    @Test
    void aiChat() {
        AiChatProperties p = bind(AiChatProperties.class);
        assertThat(p.getPrice().getChatInput()).isEqualTo(1.5);
        assertThat(p.getTopK()).isEqualTo(10);
    }

    @Test
    void videoSuggestionWatchHistoryWarmupAndHls() {
        assertThat(bind(VideoSuggestionProperties.class).getDailyLimit()).isEqualTo(9);
        assertThat(bind(WatchHistoryProperties.class).getMaxEntries()).isEqualTo(12);
        WarmupProperties warmup = bind(WarmupProperties.class);
        assertThat(warmup.getRounds()).isEqualTo(2);
        assertThat(warmup.isEnabled()).isTrue();
        HlsProperties hls = bind(HlsProperties.class);
        assertThat(hls.getTimeout()).isEqualTo(Duration.ofMinutes(3));
        assertThat(hls.getMinFreeDiskBytes()).isEqualTo(1073741824L);
    }

    @Test
    void googleOauthAndGitHub() {
        GoogleOauthProperties oauth = bind(GoogleOauthProperties.class);
        assertThat(oauth.getClientId()).isEqualTo("cid");
        assertThat(oauth.isConfigured()).isFalse();
        GitHubProperties github = bind(GitHubProperties.class);
        assertThat(github.getOwner()).isEqualTo("someone");
        assertThat(github.getRepo()).isEqualTo("assessment");
    }

    @Test
    void payment() {
        PaymentProperties p = bind(PaymentProperties.class);
        assertThat(p.getSepay().getQrBaseUrl()).isEqualTo("https://qr.example");
        assertThat(p.getCodePrefix()).isEqualTo("FM");
    }

    @Test
    void authAndEmailSetting() {
        assertThat(bind(AuthProperties.class).isPasswordLoginEnabled()).isFalse();
        EmailSettingProperties email = bind(EmailSettingProperties.class);
        assertThat(email.getWhitelistAsList()).containsExactly("a@x.com", "b@x.com");
        assertThat(email.getMaxDailyEmails()).isZero();
    }
}
