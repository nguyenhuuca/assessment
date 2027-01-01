package com.canhlabs.funnyapp.web;

import com.canhlabs.funnyapp.cache.TestCaches;
import com.canhlabs.funnyapp.aop.RateLimitAspect;
import com.canhlabs.funnyapp.aop.SlidingWindowRateLimiter;
import com.canhlabs.funnyapp.dto.auth.JwtVerificationResultDto;
import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.exception.UnauthorizedException;
import com.canhlabs.funnyapp.filter.JWTAuthenticationFilter;
import com.canhlabs.funnyapp.filter.JwtProvider;
import com.canhlabs.funnyapp.service.aichat.AiChatQuotaService;
import com.canhlabs.funnyapp.service.aichat.AiChatService;
import com.canhlabs.funnyapp.service.aichat.QuotaStatus;
import com.canhlabs.funnyapp.utils.AppConstant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.cache.test.autoconfigure.AutoConfigureCache;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real JWTAuthenticationFilter (JwtProvider mocked): proves /ai-chat is not public. */
@AutoConfigureCache
@WebMvcTest(AiChatController.class)
@Import(AiChatControllerTest.TestSecurity.class)
class AiChatControllerTest {

    @TestConfiguration
    static class TestSecurity {
        @Bean
        SecurityFilterChain filterChain(HttpSecurity http, JWTAuthenticationFilter jwtFilter) throws Exception {
            return http
                    .csrf(AbstractHttpConfigurer::disable)
                    .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                    .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                    .build();
        }

        @Bean
        SlidingWindowRateLimiter slidingWindowRateLimiter() {
            return new SlidingWindowRateLimiter(TestCaches.factory());
        }

        @Bean
        RateLimitAspect rateLimitAspect(SlidingWindowRateLimiter limiter) {
            return new RateLimitAspect(limiter);
        }
    }

    private static final String BASE = AppConstant.API.BASE_URL + "/ai-chat";
    private static final String TOKEN = "Bearer good-token";
    private static final long USER_ID = 7L;

    @MockitoBean
    AiChatQuotaService quotaService;

    @MockitoBean
    AiChatService aiChatService;

    @MockitoBean
    JwtProvider jwtProvider;

    @MockitoBean
    com.canhlabs.funnyapp.cache.CredentialsVersionCache credentialsVersionCache;

    @Autowired
    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        JwtVerificationResultDto ok = new JwtVerificationResultDto();
        ok.setData(UserDetailDto.builder().id(USER_ID).email("u@x.com").role("USER").build());
        when(jwtProvider.verifyToken(any())).thenAnswer(inv -> {
            if (TOKEN.equals(inv.getArgument(0))) {
                return ok;
            }
            throw new UnauthorizedException("TOKEN_INVALID", 601);
        });
    }

    @Test
    void guests_get401() throws Exception {
        mockMvc.perform(get(BASE + "/quota").servletPath(BASE + "/quota")).andExpect(status().isUnauthorized());
        mockMvc.perform(post(BASE + "/opened").servletPath(BASE + "/opened")
                .contentType(MediaType.APPLICATION_JSON).content("{\"videoId\":5}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(quotaService);
    }

    @Test
    void quota_returnsContractShape() throws Exception {
        when(quotaService.status(any())).thenReturn(new QuotaStatus(true, false, 20, 3, 17,
                OffsetDateTime.parse("2026-12-10T00:00:00+07:00")));

        mockMvc.perform(get(BASE + "/quota").servletPath(BASE + "/quota").header("Authorization", TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.exempt").value(false))
                .andExpect(jsonPath("$.data.limit").value(20))
                .andExpect(jsonPath("$.data.used").value(3))
                .andExpect(jsonPath("$.data.remaining").value(17))
                .andExpect(jsonPath("$.data.resetsAt").value("2026-12-10T00:00:00+07:00"));
    }

    @Test
    void opened_returns204() throws Exception {
        mockMvc.perform(post(BASE + "/opened").servletPath(BASE + "/opened").header("Authorization", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"videoId\":48}"))
                .andExpect(status().isNoContent());
    }

    @Test
    void opened_missingOrNonPositiveVideoId_returns400() throws Exception {
        for (String body : new String[]{"{}", "{\"videoId\":0}", "{\"videoId\":-3}"}) {
            mockMvc.perform(post(BASE + "/opened").servletPath(BASE + "/opened").header("Authorization", TOKEN)
                    .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void messages_guest_get401() throws Exception {
        mockMvc.perform(post(BASE + "/messages").servletPath(BASE + "/messages")
                .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hi\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(aiChatService);
    }

    @Test
    void messages_streamsWithNoBufferingHeaders() throws Exception {
        when(aiChatService.stream(any(), any())).thenReturn(new org.springframework.web.servlet.mvc.method.annotation.SseEmitter());

        mockMvc.perform(post(BASE + "/messages").servletPath(BASE + "/messages").header("Authorization", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hi\"}"))
                .andExpect(request().asyncStarted())
                .andExpect(header().string("X-Accel-Buffering", "no"))
                .andExpect(header().string("Cache-Control", "no-cache"));
    }

    @Test
    void messages_serviceRefusal_isJsonErrorNotStream() throws Exception {
        when(aiChatService.stream(any(), any())).thenThrow(
                com.canhlabs.funnyapp.exception.CustomException.of(org.springframework.http.HttpStatus.CONFLICT, 409, "error.aiChat.busy"));

        mockMvc.perform(post(BASE + "/messages").servletPath(BASE + "/messages").header("Authorization", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hi\"}"))
                .andExpect(status().isConflict());
    }

    /**
     * Regression (2026-12-10): the webapp sends this exact Accept header (sseStream.js). With only text/event-stream
     * Spring could not render the JSON refusal and answered 500 instead of 409; listing application/json keeps it 409.
     */
    @Test
    void messages_serviceRefusal_withBrowserAcceptHeader_isJson409() throws Exception {
        when(aiChatService.stream(any(), any())).thenThrow(
                com.canhlabs.funnyapp.exception.CustomException.of(org.springframework.http.HttpStatus.CONFLICT, 409, "error.aiChat.busy"));

        mockMvc.perform(post(BASE + "/messages").servletPath(BASE + "/messages").header("Authorization", TOKEN)
                .header("Accept", "text/event-stream, application/json")
                .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hi\"}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error.code").value("error.aiChat.busy"));
    }
}
