package com.canhlabs.funnyapp.web;

import com.canhlabs.funnyapp.cache.TestCaches;
import com.canhlabs.funnyapp.dto.admin.AdminHlsStatusDto;
import com.canhlabs.funnyapp.dto.admin.AdminStatsDto;
import com.canhlabs.funnyapp.enums.HlsStatus;
import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.enums.Permission;
import com.canhlabs.funnyapp.enums.UserRole;
import com.canhlabs.funnyapp.filter.JWTAuthenticationFilter;
import com.canhlabs.funnyapp.filter.WebSecurityConfig;
import com.canhlabs.funnyapp.dto.admin.AdminCommentDto;
import com.canhlabs.funnyapp.dto.admin.HardDeleteCommentsResultDto;
import com.canhlabs.funnyapp.enums.CommentStatus;
import com.canhlabs.funnyapp.service.admin.AdminAccountService;
import com.canhlabs.funnyapp.service.admin.AdminCommentService;
import org.springframework.data.domain.Page;
import com.canhlabs.funnyapp.service.admin.AdminVideoService;
import com.canhlabs.funnyapp.service.user.FeatureFlagService;
import com.canhlabs.funnyapp.service.user.PermissionService;
import com.canhlabs.funnyapp.service.user.PermissionServiceImpl;
import com.canhlabs.funnyapp.utils.AppConstant;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.cache.test.autoconfigure.AutoConfigureCache;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.expression.method.MethodSecurityExpressionHandler;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AnnotationTemplateExpressionDefaults;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests verifying that @HasPermission enforces bitwise permission at the HTTP layer.
 * AdminControllerTest uses @InjectMocks which bypasses Spring Security — these tests fill that gap.
 *
 * Uses the REAL PermissionServiceImpl (imported via @Import) so that:
 * - SpEL @permissionServiceImpl resolves to the actual production bean
 * - PermissionServiceImpl.hasBits() is called on every request — breakpoints work
 * - Only FeatureFlagService is mocked (its only external dependency)
 *
 * The injected Authentication mirrors exactly what JWTAuthenticationFilter builds in
 * production: principal = email (String), authorities = ROLE_x, details = UserDetailDto
 * (carrying the permissions bitmask). @HasPermission reads authentication.details.permissions,
 * so this shape must match or the test would pass against a principal layout the real filter
 * never produces.
 *
 * Flag behaviour: setUp configures the flag ON so real bitwise checks run.
 * The flagOff test overrides the mock to return false, triggering the bypass path.
 */
@AutoConfigureCache
@WebMvcTest({AdminVideoController.class, AdminCommentController.class, AdminAccountController.class})
@Import(AdminControllerPermissionTest.TestSecurity.class)
class AdminControllerPermissionTest {

    @TestConfiguration
    @EnableMethodSecurity
    static class TestSecurity {
        @Bean
        SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
            return http
                    .csrf(AbstractHttpConfigurer::disable)
                    .authorizeHttpRequests(auth -> auth
                            .requestMatchers("/v1/funny-app/admin/reports/**").hasAnyRole("CONTRIBUTOR", "ADMIN", "SUPER_ADMIN")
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

        // Real PermissionServiceImpl wired with the FeatureFlagService mock from the test.
        // Declaring it here ensures the bean name is "permissionServiceImpl" (method name)
        // so SpEL @permissionServiceImpl resolves to the actual production code — not a mock.
        @Bean
        PermissionService permissionServiceImpl(FeatureFlagService featureFlagService) {
            PermissionServiceImpl svc = new PermissionServiceImpl(TestCaches.factory());
            svc.injectFeatureFlagService(featureFlagService);
            return svc;
        }
    }

    private static final String STATS_URL = AppConstant.API.BASE_URL + "/admin/stats";

    // Only FeatureFlagService is mocked; PermissionServiceImpl itself is the real bean.
    @MockitoBean FeatureFlagService featureFlagService;
    @MockitoBean JWTAuthenticationFilter jwtFilter;
    @MockitoBean AdminVideoService adminVideoService;
    @MockitoBean AdminAccountService adminAccountService;
    @MockitoBean AdminCommentService adminCommentService;
    @MockitoBean com.canhlabs.funnyapp.service.admin.AdminVideoBulkService adminVideoBulkService;
    @MockitoBean com.canhlabs.funnyapp.service.admin.AdminAccountBulkService adminAccountBulkService;

    @Autowired MockMvc mockMvc;
    @Autowired PermissionService permissionService;

    @BeforeEach
    void setUp() throws Exception {
        // the real PermissionServiceImpl caches the flag for 15 s; each test sets its own value
        ((PermissionServiceImpl) permissionService).invalidateEnforcementCache();
        // JWT filter: transparent pass-through so Spring Security filters run normally
        doAnswer(inv -> {
            inv.<FilterChain>getArgument(2)
               .doFilter(inv.<ServletRequest>getArgument(0),
                         inv.<ServletResponse>getArgument(1));
            return null;
        }).when(jwtFilter).doFilter(any(), any(), any());

        // Flag ON → real PermissionServiceImpl.hasBits() performs actual bitwise check
        when(featureFlagService.isEnabled(eq(AppConstant.Flags.PERMISSION_ENFORCEMENT), anyBoolean()))
                .thenReturn(true);
    }

    // ── 200 OK ────────────────────────────────────────────────────────────────

    @Test
    void getStats_adminRoleWithAdminBit_returns200() throws Exception {
        when(adminVideoService.getStats()).thenReturn(stats());

        mockMvc.perform(get(STATS_URL)
                        .with(authentication(principal(UserRole.ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isOk());
    }

    @Test
    void getStats_adminRoleWithAllBits_returns200() throws Exception {
        when(adminVideoService.getStats()).thenReturn(stats());
        int allBits = 0;
        for (Permission p : Permission.values()) allBits |= p.getBit();

        mockMvc.perform(get(STATS_URL)
                        .with(authentication(principal(UserRole.ADMIN, allBits))))
                .andExpect(status().isOk());
    }

    @Test
    void getStats_superAdminInheritsAdmin_returns200() throws Exception {
        when(adminVideoService.getStats()).thenReturn(stats());

        mockMvc.perform(get(STATS_URL)
                        .with(authentication(principal(UserRole.SUPER_ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isOk());
    }

    // ── HLS toggles: SUPER_ADMIN only (FR-2) ──────────────────────────────────

    private static final String HLS_URL = AppConstant.API.BASE_URL + "/admin/videos/42/hls";

    @Test
    void enableHls_admin_returns403() throws Exception {
        mockMvc.perform(put(HLS_URL)
                        .with(authentication(principal(UserRole.ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isForbidden());
        verifyNoInteractions(adminVideoService);
    }

    @Test
    void disableHls_admin_returns403() throws Exception {
        mockMvc.perform(delete(HLS_URL)
                        .with(authentication(principal(UserRole.ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isForbidden());
        verifyNoInteractions(adminVideoService);
    }

    @Test
    void enableHls_superAdmin_returns200() throws Exception {
        when(adminVideoService.enableHls(42L)).thenReturn(
                AdminHlsStatusDto.builder().id(42L).hlsStatus(HlsStatus.PENDING).build());

        mockMvc.perform(put(HLS_URL)
                        .with(authentication(principal(UserRole.SUPER_ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isOk());
        verify(adminVideoService).enableHls(42L);
    }

    @Test
    void disableHls_superAdmin_returns200() throws Exception {
        when(adminVideoService.disableHls(42L)).thenReturn(
                AdminHlsStatusDto.builder().id(42L).hlsStatus(HlsStatus.NONE).build());

        mockMvc.perform(delete(HLS_URL)
                        .with(authentication(principal(UserRole.SUPER_ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isOk());
        verify(adminVideoService).disableHls(42L);
    }

    @Test
    void enableHls_superAdminWithoutAdminBit_returns403() throws Exception {
        mockMvc.perform(put(HLS_URL)
                        .with(authentication(principal(UserRole.SUPER_ADMIN, Permission.READ.getBit()))))
                .andExpect(status().isForbidden());
    }

    // ── account management: open to ADMIN and SUPER_ADMIN; ranking is checked in the service ─

    private static final String ROLE_URL = AppConstant.API.BASE_URL + "/admin/accounts/10/role";
    private static final String ACCOUNT_URL = AppConstant.API.BASE_URL + "/admin/accounts/10";

    @Test
    void updateRole_admin_reachesService() throws Exception {
        mockMvc.perform(patch(ROLE_URL)
                        .contentType("application/json").content("{\"role\":\"USER\"}")
                        .with(authentication(principal(UserRole.ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isOk());
        verify(adminAccountService).updateRole(10L, 1L, UserRole.USER);
    }

    @Test
    void deleteAccount_superAdmin_reachesService() throws Exception {
        mockMvc.perform(delete(ACCOUNT_URL)
                        .with(authentication(principal(UserRole.SUPER_ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isOk());
        verify(adminAccountService).deleteAccount(10L, 1L);
    }

    @Test
    void updateRole_userRole_returns403() throws Exception {
        mockMvc.perform(patch(ROLE_URL)
                        .contentType("application/json").content("{\"role\":\"USER\"}")
                        .with(authentication(principal(UserRole.USER, Permission.ADMIN.getBit()))))
                .andExpect(status().isForbidden());
        verifyNoInteractions(adminAccountService);
    }

    @Test
    void updateVideoDetails_userRole_returns403() throws Exception {
        mockMvc.perform(patch(AppConstant.API.BASE_URL + "/admin/videos/5/details")
                        .contentType("application/json").content("{\"title\":\"T\"}")
                        .with(authentication(principal(UserRole.USER, Permission.ADMIN.getBit()))))
                .andExpect(status().isForbidden());
        verifyNoInteractions(adminVideoService);
    }

    @Test
    void updateVideoDetails_admin_reachesService() throws Exception {
        mockMvc.perform(patch(AppConstant.API.BASE_URL + "/admin/videos/5/details")
                        .contentType("application/json").content("{\"title\":\"T\",\"description\":\"D\"}")
                        .with(authentication(principal(UserRole.ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isOk());
        verify(adminVideoService).updateDetails(5L, "T", "D", null);
    }

    // ── 403: ROLE_ADMIN present but ADMIN bit missing (@HasPermission blocks) ─

    @Test
    void getStats_adminRoleButReadBitOnly_returns403() throws Exception {
        mockMvc.perform(get(STATS_URL)
                        .with(authentication(principal(UserRole.ADMIN, Permission.READ.getBit()))))
                .andExpect(status().isForbidden());
    }

    @Test
    void getStats_adminRoleButZeroBits_returns403() throws Exception {
        mockMvc.perform(get(STATS_URL)
                        .with(authentication(principal(UserRole.ADMIN, 0))))
                .andExpect(status().isForbidden());
    }

    @Test
    void getStats_adminRoleWithWriteExecDeleteButNotAdmin_returns403() throws Exception {
        int bits = Permission.WRITE.getBit() | Permission.EXEC.getBit() | Permission.DELETE.getBit();
        mockMvc.perform(get(STATS_URL)
                        .with(authentication(principal(UserRole.ADMIN, bits))))
                .andExpect(status().isForbidden());
    }

    // ── 403: ROLE_USER (URL-level rule blocks before method security runs) ────

    @Test
    void getStats_userRoleWithAdminBit_returns403() throws Exception {
        mockMvc.perform(get(STATS_URL)
                        .with(authentication(principal(UserRole.USER, Permission.ADMIN.getBit()))))
                .andExpect(status().isForbidden());
    }

    // ── 403: no authentication ────────────────────────────────────────────────

    @Test
    void getStats_noAuthentication_returns403() throws Exception {
        mockMvc.perform(get(STATS_URL))
                .andExpect(status().isForbidden());
    }

    // ── flag OFF: PermissionServiceImpl.hasBits returns true regardless of bits

    @Test
    void getStats_flagOff_adminRoleGrantedEvenWithZeroBits() throws Exception {
        when(featureFlagService.isEnabled(eq(AppConstant.Flags.PERMISSION_ENFORCEMENT), anyBoolean()))
                .thenReturn(false);  // flag OFF → hasBits bypasses check → grants access
        when(adminVideoService.getStats()).thenReturn(stats());

        mockMvc.perform(get(STATS_URL)
                        .with(authentication(principal(UserRole.ADMIN, 0))))
                .andExpect(status().isOk());
    }

    // ── comments moderation ───────────────────────────────────────────────────

    private static final String COMMENTS_URL = AppConstant.API.BASE_URL + "/admin/comments";
    private static final String MODERATE_URL =
            COMMENTS_URL + "/00000000-0000-0000-0000-000000000001/moderation";

    @Test
    void getComments_admin_returns200AndPassesPagingAndFilters() throws Exception {
        when(adminCommentService.getComments(any(), any(), any(), any())).thenReturn(Page.empty());

        mockMvc.perform(get(COMMENTS_URL)
                        .param("page", "2").param("size", "5")
                        .param("status", "REMOVED").param("q", "spam").param("videoId", "14")
                        .with(authentication(principal(UserRole.ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isOk());

        verify(adminCommentService).getComments(
                argThat(p -> p.getPageNumber() == 2 && p.getPageSize() == 5),
                eq(CommentStatus.REMOVED), eq("spam"), eq("14"));
    }

    @Test
    void getComments_defaultsToSize20SortedByCreatedAtDesc() throws Exception {
        when(adminCommentService.getComments(any(), any(), any(), any())).thenReturn(Page.empty());

        mockMvc.perform(get(COMMENTS_URL)
                        .with(authentication(principal(UserRole.ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isOk());

        verify(adminCommentService).getComments(
                argThat(p -> p.getPageSize() == 20
                        && p.getSort().getOrderFor("createdAt") != null
                        && p.getSort().getOrderFor("createdAt").isDescending()),
                isNull(), isNull(), isNull());
    }

    @Test
    void getComments_userRole_returns403() throws Exception {
        mockMvc.perform(get(COMMENTS_URL)
                        .with(authentication(principal(UserRole.USER, Permission.ADMIN.getBit()))))
                .andExpect(status().isForbidden());
        verifyNoInteractions(adminCommentService);
    }

    @Test
    void moderateComment_admin_returns200() throws Exception {
        when(adminCommentService.moderate(any(), any())).thenReturn(AdminCommentDto.builder().build());

        mockMvc.perform(patch(MODERATE_URL)
                        .contentType("application/json")
                        .content("{\"action\":\"REMOVE\",\"reason\":\"SPAM\"}")
                        .with(authentication(principal(UserRole.ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isOk());
    }

    @Test
    void moderateComment_missingAction_returns400() throws Exception {
        mockMvc.perform(patch(MODERATE_URL)
                        .contentType("application/json")
                        .content("{\"reason\":\"SPAM\"}")
                        .with(authentication(principal(UserRole.ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(adminCommentService);
    }

    @Test
    void moderateComment_noteTooLong_returns400() throws Exception {
        mockMvc.perform(patch(MODERATE_URL)
                        .contentType("application/json")
                        .content("{\"action\":\"REMOVE\",\"reason\":\"OTHER\",\"note\":\"" + "x".repeat(501) + "\"}")
                        .with(authentication(principal(UserRole.ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void moderateComment_userRole_returns403() throws Exception {
        mockMvc.perform(patch(MODERATE_URL)
                        .contentType("application/json")
                        .content("{\"action\":\"RESTORE\"}")
                        .with(authentication(principal(UserRole.USER, Permission.ADMIN.getBit()))))
                .andExpect(status().isForbidden());
    }

    @Test
    void moderateComment_adminWithoutAdminBit_returns403() throws Exception {
        mockMvc.perform(patch(MODERATE_URL)
                        .contentType("application/json")
                        .content("{\"action\":\"RESTORE\"}")
                        .with(authentication(principal(UserRole.ADMIN, Permission.READ.getBit()))))
                .andExpect(status().isForbidden());
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    // Mirrors JWTAuthenticationFilter.doFilterInternal(): principal is the email (String),
    // authorities carry the role, and the full UserDetailDto (with the permissions bitmask)
    // is stashed in Authentication.details rather than as the principal.
    private Authentication principal(UserRole role, int permBits) {
        UserDetailDto user = UserDetailDto.builder()
                .id(1L).email("tester@test.com")
                .role(role.name()).permissions(permBits)
                .build();
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(user.getEmail(), null, authorities);
        authentication.setDetails(user);
        return authentication;
    }

    private AdminStatsDto stats() {
        return AdminStatsDto.builder()
                .totalVideos(10L).totalUsers(5L).pendingCount(1L).flaggedCount(0L)
                .build();
    }

    // ── bulk comments moderation ──────────────────────────────────────────────

    private static final String BULK_URL = AppConstant.API.BASE_URL + "/admin/comments/moderation";

    @Test
    void bulkModerate_admin_returns200() throws Exception {
        when(adminCommentService.bulkModerate(any())).thenReturn(
                com.canhlabs.funnyapp.dto.admin.BulkModerationResultDto.builder().requested(1).updated(1).build());

        mockMvc.perform(patch(BULK_URL)
                        .contentType("application/json")
                        .content("{\"ids\":[\"" + java.util.UUID.randomUUID() + "\"],\"action\":\"REMOVE\",\"reason\":\"SPAM\"}")
                        .with(authentication(principal(UserRole.ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isOk());
    }

    @Test
    void bulkModerate_emptyIds_returns400() throws Exception {
        mockMvc.perform(patch(BULK_URL)
                        .contentType("application/json")
                        .content("{\"ids\":[],\"action\":\"RESTORE\"}")
                        .with(authentication(principal(UserRole.ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(adminCommentService);
    }

    @Test
    void bulkModerate_tooManyIds_returns400() throws Exception {
        String ids = java.util.stream.IntStream.range(0, 101)
                .mapToObj(i -> "\"" + java.util.UUID.randomUUID() + "\"")
                .collect(java.util.stream.Collectors.joining(","));
        mockMvc.perform(patch(BULK_URL)
                        .contentType("application/json")
                        .content("{\"ids\":[" + ids + "],\"action\":\"RESTORE\"}")
                        .with(authentication(principal(UserRole.ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(adminCommentService);
    }

    @Test
    void bulkModerate_userRole_returns403() throws Exception {
        mockMvc.perform(patch(BULK_URL)
                        .contentType("application/json")
                        .content("{\"ids\":[\"" + java.util.UUID.randomUUID() + "\"],\"action\":\"RESTORE\"}")
                        .with(authentication(principal(UserRole.USER, Permission.ADMIN.getBit()))))
                .andExpect(status().isForbidden());
    }

    // ── comments hard delete ──────────────────────────────────────────────────

    private static final String HARD_DELETE_URL = COMMENTS_URL + "/hard-delete";

    @Test
    void hardDeleteComments_admin_returns200() throws Exception {
        when(adminCommentService.hardDelete(any())).thenReturn(HardDeleteCommentsResultDto.builder().deleted(1).build());

        mockMvc.perform(post(HARD_DELETE_URL)
                        .contentType("application/json")
                        .content("{\"ids\":[\"00000000-0000-0000-0000-000000000001\"]}")
                        .with(authentication(principal(UserRole.ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isOk());

        verify(adminCommentService).hardDelete(List.of(UUID.fromString("00000000-0000-0000-0000-000000000001")));
    }

    @Test
    void hardDeleteComments_emptyIds_returns400() throws Exception {
        mockMvc.perform(post(HARD_DELETE_URL)
                        .contentType("application/json")
                        .content("{\"ids\":[]}")
                        .with(authentication(principal(UserRole.ADMIN, Permission.ADMIN.getBit()))))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(adminCommentService);
    }

    @Test
    void hardDeleteComments_userRole_returns403() throws Exception {
        mockMvc.perform(post(HARD_DELETE_URL)
                        .contentType("application/json")
                        .content("{\"ids\":[\"00000000-0000-0000-0000-000000000001\"]}")
                        .with(authentication(principal(UserRole.USER, Permission.ADMIN.getBit()))))
                .andExpect(status().isForbidden());
        verifyNoInteractions(adminCommentService);
    }

    // ── bulk videos ───────────────────────────────────────────────────────────

    private static final String VIDEOS_BULK_URL = AppConstant.API.BASE_URL + "/admin/videos/bulk";

    private org.springframework.test.web.servlet.ResultActions postVideosBulk(String body, UserRole role) throws Exception {
        return mockMvc.perform(post(VIDEOS_BULK_URL)
                .contentType("application/json")
                .content(body)
                .with(authentication(principal(role, Permission.ADMIN.getBit()))));
    }

    @Test
    void bulkVideos_admin_returns200() throws Exception {
        when(adminVideoBulkService.bulk(any())).thenReturn(
                com.canhlabs.funnyapp.dto.admin.BulkResultDto.builder().requested(1).updated(1).build());

        postVideosBulk("{\"ids\":[1],\"action\":\"STATUS\",\"status\":\"PUBLISHED\"}", UserRole.ADMIN)
                .andExpect(status().isOk());
    }

    @Test
    void bulkVideos_userRole_returns403() throws Exception {
        postVideosBulk("{\"ids\":[1],\"action\":\"DELETE\"}", UserRole.USER)
                .andExpect(status().isForbidden());
        verifyNoInteractions(adminVideoBulkService);
    }

    @Test
    void bulkVideos_emptyIds_returns400() throws Exception {
        postVideosBulk("{\"ids\":[],\"action\":\"DELETE\"}", UserRole.ADMIN)
                .andExpect(status().isBadRequest());
        verifyNoInteractions(adminVideoBulkService);
    }

    @Test
    void bulkVideos_tooManyIds_returns400() throws Exception {
        String ids = java.util.stream.IntStream.rangeClosed(1, 101)
                .mapToObj(String::valueOf)
                .collect(java.util.stream.Collectors.joining(","));
        postVideosBulk("{\"ids\":[" + ids + "],\"action\":\"DELETE\"}", UserRole.ADMIN)
                .andExpect(status().isBadRequest());
        verifyNoInteractions(adminVideoBulkService);
    }

    @Test
    void bulkVideos_statusActionWithoutStatus_returns400() throws Exception {
        postVideosBulk("{\"ids\":[1],\"action\":\"STATUS\"}", UserRole.ADMIN)
                .andExpect(status().isBadRequest());
        verifyNoInteractions(adminVideoBulkService);
    }

    @Test
    void bulkVideos_visibilityActionWithoutVisibility_returns400() throws Exception {
        postVideosBulk("{\"ids\":[1],\"action\":\"VISIBILITY\"}", UserRole.ADMIN)
                .andExpect(status().isBadRequest());
        verifyNoInteractions(adminVideoBulkService);
    }
    // ── bulk accounts ─────────────────────────────────────────────────────────

    private org.springframework.test.web.servlet.ResultActions postAccountsBulk(String body, UserRole role) throws Exception {
        return mockMvc.perform(post(AppConstant.API.BASE_URL + "/admin/accounts/bulk")
                .contentType("application/json")
                .content(body)
                .with(authentication(principal(role, Permission.ADMIN.getBit()))));
    }

    @Test
    void bulkAccounts_admin_returns200() throws Exception {
        when(adminAccountBulkService.bulk(any(), any())).thenReturn(
                com.canhlabs.funnyapp.dto.admin.BulkResultDto.builder().requested(1).updated(1).build());

        postAccountsBulk("{\"ids\":[5],\"action\":\"GRANT_PERMISSION\",\"permission\":\"WRITE\"}", UserRole.ADMIN)
                .andExpect(status().isOk());
    }

    @Test
    void bulkAccounts_userRole_returns403() throws Exception {
        postAccountsBulk("{\"ids\":[5],\"action\":\"DELETE\"}", UserRole.USER)
                .andExpect(status().isForbidden());
        verifyNoInteractions(adminAccountBulkService);
    }

    @Test
    void bulkAccounts_emptyIds_returns400() throws Exception {
        postAccountsBulk("{\"ids\":[],\"action\":\"DELETE\"}", UserRole.ADMIN)
                .andExpect(status().isBadRequest());
        verifyNoInteractions(adminAccountBulkService);
    }

    @Test
    void bulkAccounts_tooManyIds_returns400() throws Exception {
        String ids = java.util.stream.LongStream.rangeClosed(1, 101).mapToObj(String::valueOf)
                .collect(java.util.stream.Collectors.joining(","));
        postAccountsBulk("{\"ids\":[" + ids + "],\"action\":\"DELETE\"}", UserRole.ADMIN)
                .andExpect(status().isBadRequest());
        verifyNoInteractions(adminAccountBulkService);
    }

    @Test
    void bulkAccounts_roleActionWithoutRole_returns400() throws Exception {
        postAccountsBulk("{\"ids\":[5],\"action\":\"ROLE\"}", UserRole.ADMIN)
                .andExpect(status().isBadRequest());
        verifyNoInteractions(adminAccountBulkService);
    }

    @Test
    void bulkAccounts_permissionActionWithoutPermission_returns400() throws Exception {
        postAccountsBulk("{\"ids\":[5],\"action\":\"REVOKE_PERMISSION\"}", UserRole.ADMIN)
                .andExpect(status().isBadRequest());
        verifyNoInteractions(adminAccountBulkService);
    }

    @Test
    void bulkAccounts_unknownRoleOrPermissionName_returns400() throws Exception {
        postAccountsBulk("{\"ids\":[5],\"action\":\"ROLE\",\"role\":\"ROOT\"}", UserRole.ADMIN)
                .andExpect(status().isBadRequest());
        postAccountsBulk("{\"ids\":[5],\"action\":\"GRANT_PERMISSION\",\"permission\":\"NOPE\"}", UserRole.ADMIN)
                .andExpect(status().isBadRequest());
        verifyNoInteractions(adminAccountBulkService);
    }
}
