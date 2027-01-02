// File: src/test/java/com/canhlabs/funnyapp/share/ConverterTest.java
package com.canhlabs.funnyapp.service.support;

import com.canhlabs.funnyapp.entity.ShareLink;
import com.canhlabs.funnyapp.entity.User;
import com.canhlabs.funnyapp.entity.VideoSource;
import com.canhlabs.funnyapp.enums.HlsStatus;
import com.canhlabs.funnyapp.enums.UserRole;
import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.dto.user.UserInfoDto;
import com.canhlabs.funnyapp.dto.video.VideoDto;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ConverterTest {

    @Test
    void toUserInfo_withAllParams_returnsUserInfoDto() {
        User user = new User();
        user.setId(1L);
        user.setUserName("test@example.com");
        user.setMfaEnabled(true);

        UserInfoDto dto = Converter.toUserInfo(user, "token", "login", "session123");
        assertThat(dto.getJwt()).isEqualTo("token");
        assertThat(dto.getAction()).isEqualTo("login");
        assertThat(dto.getSessionToken()).isEqualTo("session123");
        assertThat(dto.getUser().getEmail()).isEqualTo("test@example.com");
    }

    @Test
    void toUserInfo_withTokenAndAction_returnsUserInfoDto() {
        User user = new User();
        user.setId(2L);
        user.setUserName("user2@example.com");
        user.setMfaEnabled(false);

        UserInfoDto dto = Converter.toUserInfo(user, "token2", "register");
        assertThat(dto.getJwt()).isEqualTo("token2");
        assertThat(dto.getAction()).isEqualTo("register");
        assertThat(dto.getUser().getEmail()).isEqualTo("user2@example.com");
    }

    @Test
    void toUserInfo_withTokenOnly_returnsUserInfoDto() {
        User user = new User();
        user.setId(3L);
        user.setUserName("user3@example.com");
        user.setMfaEnabled(false);

        UserInfoDto dto = Converter.toUserInfo(user, "token3");
        assertThat(dto.getJwt()).isEqualTo("token3");
        assertThat(dto.getAction()).isNull();
        assertThat(dto.getUser().getEmail()).isEqualTo("user3@example.com");
    }

    @Test
    void toUserDetail_includesRoleForAdmin() {
        User user = User.builder().id(7L).userName("admin@example.com").role(UserRole.ADMIN).build();
        assertThat(Converter.toUserDetail(user).getRole()).isEqualTo("ADMIN");
        assertThat(Converter.toUserInfo(user, "jwt").getUser().getRole()).isEqualTo("ADMIN");
    }

    @Test
    void toUserDetail_nullRoleDefaultsToUser() {
        User user = new User();
        user.setId(8L);
        user.setUserName("u@example.com");
        user.setRole(null);
        assertThat(Converter.toUserDetail(user).getRole()).isEqualTo("USER");
    }

    @Test
    void toUserDetail_returnsUserDetailDto() {
        User user = new User();
        user.setId(4L);
        user.setUserName("user4@example.com");
        user.setMfaEnabled(true);

        UserDetailDto detail = Converter.toUserDetail(user);
        assertThat(detail.getId()).isEqualTo(4L);
        assertThat(detail.getEmail()).isEqualTo("user4@example.com");
        assertThat(detail.isMfaEnabled()).isTrue();
    }

    @Test
    void videoDtoList_returnsListOfVideoDto() {
        User user = new User();
        user.setId(5L);
        user.setUserName("user5@example.com");
        user.setMfaEnabled(false);

        ShareLink link = new ShareLink();
        link.setId(10L);
        link.setDesc("desc");
        link.setTitle("title");
        link.setEmbedLink("embed");
        link.setUrlLink("url");
        link.setUser(user);

        List<VideoDto> dtos = Converter.videoDtoList(Collections.singletonList(link));
        assertThat(dtos).hasSize(1);
        VideoDto dto = dtos.get(0);
        assertThat(dto.getId()).isEqualTo(10L);
        assertThat(dto.getDesc()).isEqualTo("desc");
        assertThat(dto.getTitle()).isEqualTo("title");
        assertThat(dto.getEmbedLink()).isEqualTo("embed");
        assertThat(dto.getUrlLink()).isEqualTo("url");
        assertThat(dto.getUserShared()).isEqualTo("user5@example.com");
    }

    @Test
    void toVideoDto_storedVideoHasNoUser_usesDefaultOwner() {
        VideoSource source = new VideoSource();
        source.setSourceId("abc");

        assertThat(Converter.toVideoDto(source, false).getUserShared()).isEqualTo("funnyapp");
    }

    @Test
    void toVideoDto_hlsUrlOnlyWhenEnabledAndReady() {
        VideoSource ready = VideoSource.builder().sourceId("abc").hlsStatus(HlsStatus.READY).build();
        VideoSource pending = VideoSource.builder().sourceId("abc").hlsStatus(HlsStatus.PENDING).build();

        assertThat(Converter.toVideoDto(ready, true).getHlsUrl())
                .isEqualTo("https://canh-labs.com/api/v1/funny-app/video-stream/hls/abc/playlist.m3u8");
        assertThat(Converter.toVideoDto(ready, false).getHlsUrl()).isNull();
        assertThat(Converter.toVideoDto(pending, true).getHlsUrl()).isNull();
    }

    @Test
    void toUserDetail_premiumStatusFollowsPremiumUntil() {
        java.time.Instant future = java.time.Instant.now().plusSeconds(3600);
        java.time.Instant past = java.time.Instant.now().minusSeconds(3600);
        User user = new User();

        UserDetailDto never = Converter.toUserDetail(user);
        assertThat(never.isPremium()).isFalse();
        assertThat(never.getPremiumUntil()).isNull();

        user.setPremiumUntil(past);
        UserDetailDto expired = Converter.toUserDetail(user);
        assertThat(expired.isPremium()).isFalse();
        assertThat(expired.getPremiumUntil()).isEqualTo(past);

        user.setPremiumUntil(future);
        UserDetailDto active = Converter.toUserDetail(user);
        assertThat(active.isPremium()).isTrue();
        assertThat(active.getPremiumUntil()).isEqualTo(future);
    }
}
