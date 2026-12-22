package com.canhlabs.funnyapp.utils;

import lombok.Builder;
import lombok.Getter;
import org.springframework.http.HttpMethod;

import java.util.List;

import static com.canhlabs.funnyapp.utils.AppConstant.API.BASE_URL;

/**
 * Hold all constant for application
 */
public class AppConstant {

    public static final String CACHE_DIR = "video-cache/";
    public static final long CACHE_SIZE = 20 * 1024 * 1024; // 5MB
    public static final long TOLERANCE_BYTES = 5 * 1024;  // 5k
    public static final String FOLDER_ID = "1uk7TUSvUkE9if6HYnY4ap2Kj0gSZ5qlz";

    private AppConstant() {
    }


    public static class API {
        private API() {
        }

        public static final String BASE_URL = "/v1/funny-app";
        public static final String TAG_API = "Funny App API";
    }

    public static class Flags {
        private Flags() {
        }

        public static final String PERMISSION_ENFORCEMENT = "permission_enforcement_enabled";
        public static final String HLS_STREAMING = "hls_streaming_enabled";
        /** AI Video Chat (ADR-0044); admin-only rollout. */
        public static final String AI_VIDEO_CHAT = "ai_video_chat_enabled";
        /** New payment orders (key predates ADR-0038 and is kept so the Harness flag does not move). */
        public static final String PAYMENTS = "sepay_payments_enabled";
        /** Missed-webhook recovery job (PAY-5); off by default, needs the provider API token as well. */
        public static final String PAYMENT_RECONCILE = "sepay_reconcile_enabled";
        /** On in the staging Harness environment only; the header then shows STAGING. Off/unreadable = prod. */
        public static final String STAGING_ENV = "staging_env_enabled";
    }

    // inner class hold all the path url that ignore the security when access to system
    public static final class WebIgnoringConfig {
        private WebIgnoringConfig() {
        }

        public static final List<PathObject> WHITE_LIST_PATH = List.of(
                PathObject.builder().path("/user/join").method(HttpMethod.POST.name()).build(),
                PathObject.builder().path("/user/login").method(HttpMethod.POST.name()).build(),
                PathObject.builder().path("/user/auth-options").method(HttpMethod.GET.name()).build(),
                PathObject.builder().path("/user/verify-magic").method(HttpMethod.GET.name()).build(),
                PathObject.builder().path("/user/mfa/verify").method(HttpMethod.POST.name()).build(),
                PathObject.builder().path("/share-links").method(HttpMethod.GET.name()).build(),
                // Environment badge (staging/prod) shown in the header before login
                PathObject.builder().path("/app-info").method(HttpMethod.GET.name()).build(),
                // Open Graph HTML for link-preview crawlers of /v/{id}; nginx sends only bots here (ADR-0047)
                PathObject.builder().path("/link-preview/v/*").method(HttpMethod.GET.name()).build(),
                // Public donation flow (guests allowed); creating an order is OPTIONAL_AUTH so a JWT is still read
                PathObject.builder().path("/payments/config").method(HttpMethod.GET.name()).build(),
                PathObject.builder().path("/payments/plans").method(HttpMethod.GET.name()).build(),
                PathObject.builder().path("/payments/orders/*").method(HttpMethod.GET.name()).build(),
                // GitHub repo webhook, authenticated by its HMAC signature instead of a JWT (ADR-0026 D7)
                PathObject.builder().path("/webhooks/github").method(HttpMethod.POST.name()).build(),
                // Payment provider webhooks, each authenticated by the provider (HMAC) instead of a JWT (ADR-0038);
                // /webhooks/sepay is the old SePay URL, still set in the SePay dashboard
                PathObject.builder().path("/webhooks/payments/*").method(HttpMethod.POST.name()).build(),
                PathObject.builder().path("/webhooks/sepay").method(HttpMethod.POST.name()).build(),
                PathObject.builder().basePath("").path("/actuator/health").method(HttpMethod.GET.name()).build(),
                PathObject.builder().basePath("").path("/actuator/info").method(HttpMethod.GET.name()).build()

        );

        /**
         * Public endpoints (guests allowed) that still read the JWT when one is supplied (to resolve the caller),
         * but never reject a missing/invalid token. Methods not listed here stay fully authenticated.
         */
        public static final List<PathObject> OPTIONAL_AUTH_PATH = List.of(
                PathObject.builder().path("/videos/*/reaction").method(HttpMethod.GET.name()).build(),
                PathObject.builder().path("/videos/*/comments").method(HttpMethod.GET.name()).build(),
                PathObject.builder().path("/videos/*/view").method(HttpMethod.POST.name()).build(),
                PathObject.builder().path("/payments/orders").method(HttpMethod.POST.name()).build(),
                PathObject.builder().path("/collections/public").method(HttpMethod.GET.name()).build(),
                PathObject.builder().path("/collections/*/videos").method(HttpMethod.GET.name()).build()
        );

        // apply for document swagger
        public static final List<String> ALLOW_ALL_METHOD = List.of(
                "/",
                "/v1/funny-app/video-stream",
                "/v1/funny-app/video-stream/**",
                "/v3/api-docs/**", "/swagger-resources", "/swagger-resources/**", "/swagger-ui/index.html",
                "/configuration/ui", "/configuration/security", "/swagger-ui.html",
                "/swagger-ui/**",
                "/webjars/**",
                "/actuator/**",
                "/v1/funny-app/top-videos",
                "/v1/funny-app/top-videos/**"
                // other public endpoints of your API may be appended to this array
        );

    }


    @Getter
    @Builder
    public static class PathObject {
        @Builder.Default
        String basePath = BASE_URL;
        String path;
        String method;

        public String getFullPath() {
            return basePath + path;
        }

    }

}
