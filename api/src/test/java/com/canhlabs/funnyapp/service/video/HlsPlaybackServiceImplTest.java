package com.canhlabs.funnyapp.service.video;

import com.canhlabs.funnyapp.cache.TestCaches;
import com.canhlabs.funnyapp.cache.PlaylistCache;
import com.canhlabs.funnyapp.streaming.HlsStorage;
import com.canhlabs.funnyapp.entity.VideoSource;
import com.canhlabs.funnyapp.enums.HlsStatus;
import com.canhlabs.funnyapp.enums.VideoStatus;
import com.canhlabs.funnyapp.enums.VideoVisibility;
import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import com.canhlabs.funnyapp.service.user.FeatureFlagService;
import com.canhlabs.funnyapp.utils.AppConstant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class HlsPlaybackServiceImplTest {

    @TempDir
    Path temp;

    @Mock VideoSourceRepository repo;
    @Mock FeatureFlagService flags;

    private HlsPlaybackServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new HlsPlaybackServiceImpl(repo, new HlsStorage(temp.resolve("hls")), flags,
                new PlaylistCache(java.time.Duration.ofMinutes(10), TestCaches.factory()));
    }

    private void file(String fileId, String name) throws IOException {
        Path f = temp.resolve("hls").resolve(fileId).resolve(name);
        Files.createDirectories(f.getParent());
        Files.writeString(f, "x");
    }

    private void video(HlsStatus hls, VideoStatus status, VideoVisibility visibility) {
        when(repo.findBySourceId("v1")).thenReturn(Optional.of(
                VideoSource.builder().sourceId("v1").hlsStatus(hls).status(status).visibility(visibility).build()));
    }

    @Test
    void findPlaylist_readyPublishedVisibleWithFile_isServed() throws IOException {
        file("v1", "playlist.m3u8");
        video(HlsStatus.READY, VideoStatus.PUBLISHED, VideoVisibility.FEED);

        assertThat(service.findPlaylist("v1")).isPresent();
    }

    @Test
    void findPlaylist_collectionOnly_isServed() throws IOException {
        file("v1", "playlist.m3u8");
        video(HlsStatus.READY, VideoStatus.PUBLISHED, VideoVisibility.COLLECTION_ONLY);

        assertThat(service.findPlaylist("v1")).isPresent();
    }

    @Test
    void findPlaylist_notServable_isEmpty() throws IOException {
        file("v1", "playlist.m3u8");
        for (HlsStatus s : new HlsStatus[]{HlsStatus.NONE, HlsStatus.PENDING, HlsStatus.PROCESSING, HlsStatus.ERROR}) {
            video(s, VideoStatus.PUBLISHED, VideoVisibility.FEED);
            assertThat(service.findPlaylist("v1")).as(s.name()).isEmpty();
        }
        video(HlsStatus.READY, VideoStatus.PUBLISHED, VideoVisibility.HIDDEN);
        assertThat(service.findPlaylist("v1")).as("hidden").isEmpty();
        video(HlsStatus.READY, VideoStatus.PENDING, VideoVisibility.FEED);
        assertThat(service.findPlaylist("v1")).as("not published").isEmpty();
    }

    @Test
    void findPlaylist_unknownVideoOrMissingFile_isEmpty() {
        assertThat(service.findPlaylist("nope")).isEmpty();
        video(HlsStatus.READY, VideoStatus.PUBLISHED, VideoVisibility.FEED);
        assertThat(service.findPlaylist("v1")).isEmpty();
    }

    @Test
    void findSegment_existingFile_noDbLookup() throws IOException {
        file("v1", "seg_0.ts");

        assertThat(service.findSegment("v1", "seg_0.ts")).isPresent();
        assertThat(service.findSegment("v1", "seg_1.ts")).isEmpty();
        verifyNoInteractions(repo);
    }

    @Test
    void findSegment_badInput_throws() {
        assertThatThrownBy(() -> service.findSegment("v1", "../x.ts")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.findSegment("..", "seg_0.ts")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void hlsEnabled_readsFlagWithFalseDefault() {
        when(flags.isEnabled(AppConstant.Flags.HLS_STREAMING, false)).thenReturn(true);

        assertThat(service.hlsEnabled()).isTrue();
    }

    @Test
    void findPlaylist_secondCallIsServedFromCache_negativesToo() throws IOException {
        file("v1", "playlist.m3u8");
        video(HlsStatus.READY, VideoStatus.PUBLISHED, VideoVisibility.FEED);

        assertThat(service.findPlaylist("v1")).isPresent();
        assertThat(service.findPlaylist("v1")).isPresent();
        org.mockito.Mockito.verify(repo, org.mockito.Mockito.times(1)).findBySourceId("v1");

        assertThat(service.findPlaylist("gone")).isEmpty();
        assertThat(service.findPlaylist("gone")).isEmpty();
        org.mockito.Mockito.verify(repo, org.mockito.Mockito.times(1)).findBySourceId("gone");
    }

    @Test
    void findPlaylist_afterInvalidateAll_reloads() throws IOException {
        PlaylistCache cache = new PlaylistCache(java.time.Duration.ofMinutes(10), TestCaches.factory());
        service = new HlsPlaybackServiceImpl(repo, new HlsStorage(temp.resolve("hls")), flags, cache);
        file("v1", "playlist.m3u8");
        video(HlsStatus.READY, VideoStatus.PUBLISHED, VideoVisibility.FEED);

        service.findPlaylist("v1");
        cache.invalidateAll();
        service.findPlaylist("v1");

        org.mockito.Mockito.verify(repo, org.mockito.Mockito.times(2)).findBySourceId("v1");
    }
}
