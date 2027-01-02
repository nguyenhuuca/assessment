package com.canhlabs.funnyapp.web;

import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.dto.video.VideoDto;
import com.canhlabs.funnyapp.service.video.StreamVideoService;
import com.canhlabs.funnyapp.utils.AppConstant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LinkPreviewControllerTest {

    private final StreamVideoService videoService = mock(StreamVideoService.class);
    private final AppProperties props = new AppProperties();
    private LinkPreviewController controller;

    @BeforeEach
    void setUp() {
        props.setDomain("https://funnyapp.canh-labs.com");
        props.setImageUrl("https://images.canh-labs.com");
        controller = new LinkPreviewController(videoService, props);
    }

    private static VideoDto video(String title, String desc, String fileId) {
        VideoDto v = new VideoDto();
        v.setId(94L);
        v.setTitle(title);
        v.setDesc(desc);
        v.setFileId(fileId);
        return v;
    }

    @Test
    void publicVideo_hasOpenGraphTagsWithTitleImageAndUrl() {
        when(videoService.findPublicVideo(94L)).thenReturn(Optional.of(video("Mượn kịch thành đôi", "Phim ngắn", "abc_123")));

        ResponseEntity<String> res = controller.video(94L);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(res.getHeaders().getContentType()).isEqualTo(MediaType.parseMediaType("text/html;charset=UTF-8"));
        assertThat(res.getHeaders().getCacheControl()).contains("max-age=600").contains("public");
        assertThat(res.getBody())
                .contains("<meta property=\"og:title\" content=\"Mượn kịch thành đôi\">")
                .contains("<meta property=\"og:description\" content=\"Phim ngắn\">")
                .contains("<meta property=\"og:image\" content=\"https://images.canh-labs.com/abc_123.jpg\">")
                .contains("<meta property=\"og:url\" content=\"https://funnyapp.canh-labs.com/v/94\">")
                .contains("<meta property=\"og:type\" content=\"video.other\">")
                .contains("<meta name=\"twitter:card\" content=\"summary_large_image\">");
    }

    @Test
    void userControlledTextIsHtmlEscaped() {
        when(videoService.findPublicVideo(94L))
                .thenReturn(Optional.of(video("\"><script>alert(1)</script>", "a & b <i>", "f1")));

        String html = controller.video(94L).getBody();

        assertThat(html).doesNotContain("<script>").doesNotContain("<i>")
                .contains("&quot;&gt;&lt;script&gt;alert(1)&lt;/script&gt;")
                .contains("a &amp; b &lt;i&gt;");
    }

    @Test
    void emptyDescription_usesDefault_andMissingFileId_hasNoImage() {
        when(videoService.findPublicVideo(94L)).thenReturn(Optional.of(video("T", "  ", null)));

        String html = controller.video(94L).getBody();

        assertThat(html).contains("content=\"" + LinkPreviewController.DEFAULT_DESCRIPTION + "\"")
                .doesNotContain("og:image")
                .contains("<meta name=\"twitter:card\" content=\"summary\">");
    }

    @Test
    void hiddenOrMissingVideo_is404WithSiteTagsOnly() {
        when(videoService.findPublicVideo(7L)).thenReturn(Optional.empty());

        ResponseEntity<String> res = controller.video(7L);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(res.getBody())
                .contains("<meta property=\"og:title\" content=\"Funny Movies\">")
                .contains("<meta property=\"og:url\" content=\"https://funnyapp.canh-labs.com/\">")
                .contains("<meta property=\"og:type\" content=\"website\">")
                .doesNotContain("/v/7");
    }

    @Test
    void longTitle_isCutOnCodePointBoundary() {
        String emojis = "😀".repeat(LinkPreviewController.MAX_TITLE + 5);

        String cut = LinkPreviewController.cut(emojis, LinkPreviewController.MAX_TITLE);

        assertThat(cut.codePointCount(0, cut.length())).isEqualTo(LinkPreviewController.MAX_TITLE);
        assertThat(cut).endsWith("…");
        assertThat(Character.isHighSurrogate(cut.charAt(cut.length() - 2))).isFalse();
        assertThat(LinkPreviewController.cut("short", 10)).isEqualTo("short");
    }

    @Test
    void endpointIsPublicGet() {
        assertThat(AppConstant.WebIgnoringConfig.WHITE_LIST_PATH)
                .anyMatch(p -> "/link-preview/v/*".equals(p.getPath()) && "GET".equals(p.getMethod()));
    }
}
