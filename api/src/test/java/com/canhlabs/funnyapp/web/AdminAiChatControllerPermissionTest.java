package com.canhlabs.funnyapp.web;

import com.canhlabs.funnyapp.cache.TestCaches;
import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.enums.Permission;
import com.canhlabs.funnyapp.enums.UserRole;
import com.canhlabs.funnyapp.filter.JWTAuthenticationFilter;
import com.canhlabs.funnyapp.filter.WebSecurityConfig;
import com.canhlabs.funnyapp.service.user.FeatureFlagService;
import com.canhlabs.funnyapp.service.user.PermissionService;
import com.canhlabs.funnyapp.service.aichat.VideoEmbeddingService;
import com.canhlabs.funnyapp.service.user.PermissionServiceImpl;
import com.canhlabs.funnyapp.utils.AppConstant;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.cache.test.autoconfigure.AutoConfigureCache;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.expression.method.MethodSecurityExpressionHandler;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AnnotationTemplateExpressionDefaults;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Re-index is an ADMIN action; same security wiring as production. */
@AutoConfigureCache
@WebMvcTest(AdminAiChatController.class)
@Import(AdminAiChatControllerPermissionTest.TestSecurity.class)
class AdminAiChatControllerPermissionTest {

    @TestConfiguration
    @EnableMethodSecurity
    static class TestSecurity {
        @Bean
        SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
            return http
                    .csrf(AbstractHttpConfigurer::disable)
                    .authorizeHttpRequests(auth -> auth
                            .requestMatchers("/v1/funny-app/admin/**").hasAnyRole("ADMIN", "SUPER_ADMIN")
                            .anyRequest().permitAll())
                    .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .build();
        }

        @Bean
        static AnnotationTemplateExpressionDefaults templateExpressionDefaults() {
            return new AnnotationTemplateExpressionDefaults();
        }

        @Bean
        static MethodSecurityExpressionHandler methodSecurityExpressionHandler() {
            return WebSecurityConfig.permissionAwareExpressionHandler();
        }

        @Bean
        PermissionService permissionServiceImpl(FeatureFlagService featureFlagService) {
            PermissionServiceImpl svc = new PermissionServiceImpl(TestCaches.factory());
            svc.injectFeatureFlagService(featureFlagService);
            return svc;
        }
    }

    private static final String URL = AppConstant.API.BASE_URL + "/admin/ai-chat/reindex";

    @MockitoBean FeatureFlagService featureFlagService;
    @MockitoBean JWTAuthenticationFilter jwtFilter;
    @MockitoBean VideoEmbeddingService embeddingService;
    @MockitoBean com.canhlabs.funnyapp.service.aichat.help.HelpDocsService helpDocsService;

    @Autowired MockMvc mockMvc;
    @Autowired PermissionService permissionService;

    @BeforeEach
    void setUp() throws Exception {
        ((PermissionServiceImpl) permissionService).invalidateEnforcementCache();
        doAnswer(inv -> {
            inv.<FilterChain>getArgument(2)
               .doFilter(inv.<ServletRequest>getArgument(0), inv.<ServletResponse>getArgument(1));
            return null;
        }).when(jwtFilter).doFilter(any(), any(), any());
        when(featureFlagService.isEnabled(eq(AppConstant.Flags.PERMISSION_ENFORCEMENT), anyBoolean())).thenReturn(false);
    }

    @Test
    void reindexOne_admin_returns202WithQueued() throws Exception {
        when(embeddingService.reindex(7L)).thenReturn(1);

        mockMvc.perform(post(URL).contentType("application/json").content("{\"videoId\":7}")
                        .with(authentication(principal(UserRole.ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.queued").value(1));
    }

    @Test
    void reindexAll_emptyBody_passesNull() throws Exception {
        when(embeddingService.reindex(null)).thenReturn(12);

        mockMvc.perform(post(URL).with(authentication(principal(UserRole.ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.queued").value(12));
    }

    @Test
    void reindex_user_returns403() throws Exception {
        mockMvc.perform(post(URL).contentType("application/json").content("{}")
                        .with(authentication(principal(UserRole.USER, Permission.ADMIN.getBit()))))
                .andExpect(status().isForbidden());
        verify(embeddingService, never()).reindex(any());
    }

    @Test
    void reindex_enforcementOn_needsAdminBit() throws Exception {
        when(featureFlagService.isEnabled(eq(AppConstant.Flags.PERMISSION_ENFORCEMENT), anyBoolean())).thenReturn(true);

        mockMvc.perform(post(URL).contentType("application/json").content("{}")
                        .with(authentication(principal(UserRole.ADMIN, 0))))
                .andExpect(status().isForbidden());
        verify(embeddingService, never()).reindex(any());
    }

    private Authentication principal(UserRole role, int permBits) {
        UserDetailDto user = UserDetailDto.builder()
                .id(1L).email("tester@test.com")
                .role(role.name()).permissions(permBits)
                .build();
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                user.getEmail(), null, List.of(new SimpleGrantedAuthority("ROLE_" + role.name())));
        authentication.setDetails(user);
        return authentication;
    }
}
