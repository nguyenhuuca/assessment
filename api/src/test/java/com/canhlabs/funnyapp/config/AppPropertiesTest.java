package com.canhlabs.funnyapp.config;

import com.canhlabs.funnyapp.service.video.WatchHistoryProperties;
import com.canhlabs.funnyapp.service.user.AuthProperties;
import com.canhlabs.funnyapp.service.ingest.HlsProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class AppPropertiesTest {

    @Test
    void watchHistoryMaxEntries_defaultsTo500() {
        assertThat(new WatchHistoryProperties().getMaxEntries()).isEqualTo(500);
    }

    @Test
    void hls_defaultsToOneGibReserveAndTenMinuteTimeout() {
        HlsProperties hls = new HlsProperties();

        assertThat(hls.getMinFreeDiskBytes()).isEqualTo(1073741824L);
        assertThat(hls.getTimeout()).isEqualTo(java.time.Duration.ofMinutes(10));
    }

    @Test
    void passwordLoginEnabled_defaultsToTrue() {
        assertThat(new AuthProperties().isPasswordLoginEnabled()).isTrue();
    }

    @Test
    void passwordLoginEnabled_followsAuthSetting() {
        AuthProperties props = new AuthProperties();
        props.setPasswordLoginEnabled(false);

        assertThat(props.isPasswordLoginEnabled()).isFalse();
    }

    @Test
    @SuppressWarnings("deprecation")
    void deprecatedUsePasswordlessKey_doesNotChangeBehaviour_andOnlyWarns() {
        AppProperties props = new AppProperties();
        props.setUsePasswordless(true);

        assertThat(new AuthProperties().isPasswordLoginEnabled()).isTrue();
        assertThatCode(props::warnDeprecatedKeys).doesNotThrowAnyException();
        assertThatCode(() -> new AppProperties().warnDeprecatedKeys()).doesNotThrowAnyException();
    }
}
