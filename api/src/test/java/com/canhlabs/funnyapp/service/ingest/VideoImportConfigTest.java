package com.canhlabs.funnyapp.service.ingest;

import com.canhlabs.funnyapp.client.VideoImportProperties;
import com.canhlabs.funnyapp.service.drive.GoogleOauthProperties;
import com.canhlabs.funnyapp.service.drive.NotConfiguredDriveUploader;
import com.canhlabs.funnyapp.service.drive.OAuthDriveUploader;
import com.canhlabs.funnyapp.service.drive.DriveUploader;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class VideoImportConfigTest {

    private final VideoImportConfig config = new VideoImportConfig();

    @Test
    void noOauthProps_wiresNotConfiguredUploader() {
        DriveUploader uploader = config.driveUploader(new GoogleOauthProperties());

        assertThat(uploader).isInstanceOf(NotConfiguredDriveUploader.class);
        assertThat(uploader.isConfigured()).isFalse();
    }

    @Test
    void partialOauthProps_stillNotConfigured() {
        GoogleOauthProperties googleOauthProps = new GoogleOauthProperties();
        googleOauthProps.setClientId("id");
        googleOauthProps.setClientSecret("  ");
        googleOauthProps.setRefreshToken("rt");

        assertThat(config.driveUploader(googleOauthProps)).isInstanceOf(NotConfiguredDriveUploader.class);
    }

    @Test
    void allOauthProps_wiresOAuthUploader_withoutBuildingClientEagerly() {
        GoogleOauthProperties googleOauthProps = new GoogleOauthProperties();
        googleOauthProps.setClientId("id");
        googleOauthProps.setClientSecret("secret");
        googleOauthProps.setRefreshToken("rt");

        DriveUploader uploader = config.driveUploader(googleOauthProps);

        assertThat(uploader).isInstanceOf(OAuthDriveUploader.class);
        assertThat(uploader.isConfigured()).isTrue();
    }

    @Test
    void videoImportDefaults_matchAdr() {
        VideoImportProperties d = new VideoImportProperties();

        assertThat(d.isEnabled()).isFalse();
        assertThat(d.getYtDlpPath()).isEqualTo("yt-dlp");
        assertThat(d.getWorkDir()).isEqualTo("/opt/data/imports");
        assertThat(d.getMaxConcurrent()).isEqualTo(1);
        assertThat(d.getMaxFileSize()).isEqualTo("1G");
        assertThat(d.getDownloadTimeout()).isEqualTo(Duration.ofMinutes(30));
        assertThat(d.getMetadataTimeout()).isEqualTo(Duration.ofSeconds(60));
        assertThat(d.getMinFreeDiskBytes()).isEqualTo(2L * 1024 * 1024 * 1024);
        assertThat(d.getCookiesPath()).isEmpty();
        assertThat(d.getBulkMax()).isEqualTo(20);
    }
}
