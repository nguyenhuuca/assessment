package com.canhlabs.funnyapp.web;

import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.dto.video.VideoDto;
import com.canhlabs.funnyapp.service.video.StreamVideoService;
import com.canhlabs.funnyapp.utils.AppConstant;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;

/**
 * Open Graph HTML for link-preview crawlers (Facebook, Zalo, Telegram…) of {@code /v/{id}} (ADR-0047).
 * nginx sends only crawler User-Agents here; people get the SPA. Hidden, unpublished and missing videos get a 404
 * with the generic site tags, so a hidden video's title never leaks.
 */
@RestController
@RequestMapping(AppConstant.API.BASE_URL + "/link-preview")
public class LinkPreviewController {

    static final String SITE_NAME = "Funny Movies";
    static final String DEFAULT_DESCRIPTION = "Xem video trên Funny Movies";
    static final int MAX_TITLE = 200;
    static final int MAX_DESCRIPTION = 300;
    private static final MediaType HTML_UTF8 = new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);

    private final StreamVideoService videoService;
    private final AppProperties appProps;

    public LinkPreviewController(StreamVideoService videoService, AppProperties appProps) {
        this.videoService = videoService;
        this.appProps = appProps;
    }

    @Operation(summary = "Link preview of a video", description = "Open Graph HTML for crawlers of /v/{id}.")
    @GetMapping(value = "/v/{id}", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> video(@PathVariable Long id) {
        Optional<VideoDto> video = videoService.findPublicVideo(id);
        String html = video.map(this::videoPage).orElseGet(this::sitePage);
        return ResponseEntity.status(video.isPresent() ? HttpStatus.OK : HttpStatus.NOT_FOUND)
                .contentType(HTML_UTF8)
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(10)).cachePublic())
                .body(html);
    }

    private String videoPage(VideoDto v) {
        String title = cut(blankTo(v.getTitle(), SITE_NAME), MAX_TITLE);
        String description = cut(blankTo(v.getDesc(), DEFAULT_DESCRIPTION), MAX_DESCRIPTION);
        String image = v.getFileId() == null || v.getFileId().isBlank() ? null
                : appProps.getImageUrl() + "/" + v.getFileId() + ".jpg";
        return page(title, description, image, appProps.getDomain() + "/v/" + v.getId(), "video.other");
    }

    private String sitePage() {
        return page(SITE_NAME, DEFAULT_DESCRIPTION, null, appProps.getDomain() + "/", "website");
    }

    static String page(String title, String description, String image, String url, String type) {
        String t = esc(title);
        String d = esc(description);
        String u = esc(url);
        StringBuilder sb = new StringBuilder(1024)
                .append("<!DOCTYPE html>\n<html lang=\"vi\">\n<head>\n<meta charset=\"utf-8\">\n")
                .append("<title>").append(t).append("</title>\n")
                .append("<meta name=\"description\" content=\"").append(d).append("\">\n")
                .append("<link rel=\"canonical\" href=\"").append(u).append("\">\n")
                .append("<meta property=\"og:site_name\" content=\"").append(SITE_NAME).append("\">\n")
                .append("<meta property=\"og:type\" content=\"").append(esc(type)).append("\">\n")
                .append("<meta property=\"og:title\" content=\"").append(t).append("\">\n")
                .append("<meta property=\"og:description\" content=\"").append(d).append("\">\n")
                .append("<meta property=\"og:url\" content=\"").append(u).append("\">\n");
        if (image != null) {
            String i = esc(image);
            sb.append("<meta property=\"og:image\" content=\"").append(i).append("\">\n")
                    .append("<meta property=\"og:image:alt\" content=\"").append(t).append("\">\n")
                    .append("<meta name=\"twitter:card\" content=\"summary_large_image\">\n")
                    .append("<meta name=\"twitter:image\" content=\"").append(i).append("\">\n");
        } else {
            sb.append("<meta name=\"twitter:card\" content=\"summary\">\n");
        }
        return sb.append("<meta name=\"twitter:title\" content=\"").append(t).append("\">\n")
                .append("<meta name=\"twitter:description\" content=\"").append(d).append("\">\n")
                .append("</head>\n<body>\n<h1>").append(t).append("</h1>\n<p>").append(d).append("</p>\n")
                .append("<p><a href=\"").append(u).append("\">").append(u).append("</a></p>\n</body>\n</html>\n")
                .toString();
    }

    private static String esc(String s) {
        return HtmlUtils.htmlEscape(s, "UTF-8");
    }

    private static String blankTo(String s, String fallback) {
        return s == null || s.isBlank() ? fallback : s.strip();
    }

    /** Cuts on a code point boundary so a surrogate pair (emoji) is never split. */
    static String cut(String s, int max) {
        if (s.codePointCount(0, s.length()) <= max) {
            return s;
        }
        return s.substring(0, s.offsetByCodePoints(0, max - 1)) + "…";
    }
}
