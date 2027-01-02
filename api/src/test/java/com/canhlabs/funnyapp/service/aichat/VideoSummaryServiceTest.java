package com.canhlabs.funnyapp.service.aichat;

import com.canhlabs.funnyapp.client.OpenAiClient;
import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.repo.AiChatUsageRepository;
import com.canhlabs.funnyapp.repo.VideoAiSummaryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class VideoSummaryServiceTest {

    static final String THUMB = "https://images.example.com/abc";

    VideoAiSummaryRepository summaries = mock(VideoAiSummaryRepository.class);
    AiChatUsageRepository usage = mock(AiChatUsageRepository.class);
    OpenAiClient openAi = mock(OpenAiClient.class);
    HttpClient http = mock(HttpClient.class);
    AppProperties props = new AppProperties();
    AiChatProperties aiChatProps = new AiChatProperties();
    VideoSummaryService service;

    @BeforeEach
    void setUp() {
        props.setGptKey("sk-test");
        props.setImageUrl("https://images.example.com");
        service = new VideoSummaryService(summaries, usage, openAi, props, aiChatProps, http);
    }

    private record Missing(Long videoId, String title, String thumbnailPath)
            implements VideoAiSummaryRepository.MissingRow {
        @Override
        public Long getVideoId() {
            return videoId;
        }

        @Override
        public String getTitle() {
            return title;
        }

        @Override
        public String getThumbnailPath() {
            return thumbnailPath;
        }
    }

    @SuppressWarnings("unchecked")
    private void image(int status, String type, byte[] body) throws Exception {
        HttpResponse<InputStream> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.headers()).thenReturn(HttpHeaders.of(
                type == null ? Map.of() : Map.of("Content-Type", List.of(type)), (a, b) -> true));
        when(response.body()).thenReturn(new ByteArrayInputStream(body));
        when(http.send(any(), any(HttpResponse.BodyHandler.class))).thenReturn((HttpResponse) response);
    }

    @Test
    void syncMissing_describesThumbnailAndStoresSummaryWithCost() throws Exception {
        when(summaries.findMissing("gpt-4o-mini", 50)).thenReturn(List.of(new Missing(3L, " Sơn  Thuỷ ", THUMB)));
        image(200, "image/jpeg; charset=binary", new byte[]{1, 2, 3});
        when(openAi.describeImage(eq("gpt-4o-mini"), eq(VideoSummaryService.SYSTEM), eq("Title: Sơn Thuỷ"),
                eq("data:image/jpeg;base64,AQID"), eq(VideoSummaryService.MAX_TOKENS)))
                .thenReturn(new OpenAiClient.VisionResult("Núi sương, nhà gỗ.", 1_000_000, 1_000_000));

        assertThat(service.syncMissing(50, () -> { })).isEqualTo(new VideoSummaryService.SyncResult(1, 0));

        verify(summaries).upsert(3L, "Núi sương, nhà gỗ.", "gpt-4o-mini", THUMB);
        verify(usage).increment(eq(0L), any(LocalDate.class), eq(0), eq(1_000_000L), eq(1_000_000L), eq(750_000L));
    }

    @Test
    void syncMissing_longSummaryIsCut() throws Exception {
        when(summaries.findMissing(anyString(), anyInt())).thenReturn(List.of(new Missing(3L, null, THUMB)));
        image(200, "image/png", new byte[]{1});
        when(openAi.describeImage(anyString(), anyString(), eq("Title: "), anyString(), anyInt()))
                .thenReturn(new OpenAiClient.VisionResult("a".repeat(900), 1, 1));

        service.syncMissing(50, () -> { });

        verify(summaries).upsert(3L, "a".repeat(VideoSummaryService.MAX_SUMMARY_CHARS), "gpt-4o-mini", THUMB);
    }

    @Test
    void syncMissing_failingVideoIsCountedAndOthersContinue_withPauseBetween() throws Exception {
        when(summaries.findMissing(anyString(), anyInt())).thenReturn(List.of(
                new Missing(1L, "a", "https://evil.example.org/x"), new Missing(2L, "b", THUMB)));
        image(200, "image/jpeg", new byte[]{1});
        when(openAi.describeImage(anyString(), anyString(), anyString(), anyString(), anyInt()))
                .thenReturn(new OpenAiClient.VisionResult("ok", 1, 1));
        AtomicInteger pauses = new AtomicInteger();

        assertThat(service.syncMissing(50, pauses::incrementAndGet)).isEqualTo(new VideoSummaryService.SyncResult(1, 1));

        assertThat(pauses).hasValue(1);
        verify(summaries, never()).upsert(eq(1L), anyString(), anyString(), anyString());
        verify(summaries).upsert(2L, "ok", "gpt-4o-mini", THUMB);
    }

    @Test
    void syncMissing_disabledOrNoKey_doesNothing() {
        aiChatProps.setSummaryEnabled(false);
        assertThat(service.syncMissing(50, () -> { })).isEqualTo(new VideoSummaryService.SyncResult(0, 0));
        aiChatProps.setSummaryEnabled(true);
        props.setGptKey(" ");
        assertThat(service.syncMissing(50, () -> { })).isEqualTo(new VideoSummaryService.SyncResult(0, 0));

        verifyNoInteractions(summaries, openAi, http, usage);
    }

    @Test
    void forget_deletesTheRow() {
        service.forget(9L);

        verify(summaries).deleteByVideoId(9L);
    }

    @Test
    void allowed_onlyHttpsOnTheImageHost() {
        assertThat(service.allowed(THUMB)).isTrue();
        assertThat(service.allowed("https://IMAGES.example.com/a")).isTrue();
        assertThat(service.allowed("http://images.example.com/a")).isFalse();
        assertThat(service.allowed("https://images.example.com:8443/a")).isFalse();
        assertThat(service.allowed("https://user@images.example.com/a")).isFalse();
        assertThat(service.allowed("https://images.example.com.evil.org/a")).isFalse();
        assertThat(service.allowed("https://169.254.169.254/latest")).isFalse();
        assertThat(service.allowed("file:///etc/passwd")).isFalse();
        assertThat(service.allowed("https://bad host/")).isFalse();
        assertThat(service.allowed(null)).isFalse();
        props.setImageUrl("");
        assertThat(service.allowed(THUMB)).isFalse();
    }

    @Test
    void download_rejectsBadStatusTypeAndSize() throws Exception {
        image(404, "image/jpeg", new byte[]{1});
        assertThatThrownBy(() -> service.download(THUMB)).hasMessage("thumbnail.http.404");

        image(200, "text/html", new byte[]{1});
        assertThatThrownBy(() -> service.download(THUMB)).hasMessage("thumbnail.type");

        image(200, null, new byte[]{1});
        assertThatThrownBy(() -> service.download(THUMB)).hasMessage("thumbnail.type");

        image(200, "image/jpeg", new byte[0]);
        assertThatThrownBy(() -> service.download(THUMB)).hasMessage("thumbnail.size");

        image(200, "image/jpeg", new byte[VideoSummaryService.MAX_IMAGE_BYTES + 1]);
        assertThatThrownBy(() -> service.download(THUMB)).hasMessage("thumbnail.size");
    }

    @Test
    void download_ioAndInterruptAreWrapped() throws Exception {
        when(http.send(any(), any(HttpResponse.BodyHandler.class))).thenThrow(new IOException("x"));
        assertThatThrownBy(() -> service.download(THUMB)).hasMessage("thumbnail.io");

        when(http.send(any(), any(HttpResponse.BodyHandler.class))).thenThrow(new InterruptedException());
        assertThatThrownBy(() -> service.download(THUMB)).hasMessage("thumbnail.interrupted");
        assertThat(Thread.interrupted()).isTrue();
    }

    @Test
    void download_hostNotAllowed_neverCallsHttp() {
        assertThatThrownBy(() -> service.download("https://evil.example.org/x")).hasMessage("thumbnail.notAllowed");

        verifyNoInteractions(http);
    }
}
