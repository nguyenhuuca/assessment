// File: api/src/test/java/com/canhlabs/funnyapp/service/user/InviteServiceTest.java
package com.canhlabs.funnyapp.service.user;

import com.canhlabs.funnyapp.service.notification.EmailLocaleResolver;
import com.canhlabs.funnyapp.service.notification.MailServiceImpl;
import com.canhlabs.funnyapp.entity.UserEmailRequest;
import com.canhlabs.funnyapp.repo.UserEmailRequestRepository;
import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.config.I18nConfig;
import com.canhlabs.funnyapp.utils.AppUtils;
import com.canhlabs.funnyapp.enums.Status;
import com.canhlabs.funnyapp.exception.CustomException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.MockitoAnnotations;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.contains;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InviteServiceTest {

    @Mock
    private UserEmailRequestRepository requestRepo;
    @Mock
    private MailServiceImpl emailSender;
    @Mock
    private AppProperties appProperties;
    @Mock
    private EmailLocaleResolver localeResolver;

    @InjectMocks
    private InviteServiceImpl inviteService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    void inviteUser_sendsInvitation_whenEmailIsValid() {
        String email = "test@abc.com";
        Long invitedByUserId = 1L;
        when(appProperties.getDomain()).thenReturn("http://localhost");
        when(localeResolver.forEmail(email)).thenReturn(Locale.ENGLISH);
        try (MockedStatic<AppUtils> utils = mockStatic(AppUtils.class)) {
            utils.when(() -> AppUtils.isValidEmail(email)).thenReturn(true);

            inviteService.inviteUser(email, invitedByUserId);

            verify(requestRepo).save(any(UserEmailRequest.class));
            verify(emailSender).sendInvitation(eq(email), eq(email), contains("/join?token="), eq(Locale.ENGLISH));
        }
    }

    @Test
    void inviteUser_passesResolvedLocaleExplicitly_toTheAsyncSend() {
        String email = "vi@abc.com";
        when(appProperties.getDomain()).thenReturn("http://localhost");
        when(localeResolver.forEmail(email)).thenReturn(I18nConfig.VI);
        try (MockedStatic<AppUtils> utils = mockStatic(AppUtils.class)) {
            utils.when(() -> AppUtils.isValidEmail(email)).thenReturn(true);

            inviteService.inviteUser(email, null);

            verify(emailSender).sendInvitation(eq(email), eq(email), contains("/join?token="), eq(I18nConfig.VI));
        }
    }

    @Test
    void inviteUser_throwsException_whenEmailIsInvalid() {
        String email = "invalid-email";
        Long invitedByUserId = 1L;
        try (MockedStatic<AppUtils> utils = mockStatic(AppUtils.class)) {
            utils.when(() -> AppUtils.isValidEmail(email)).thenReturn(false);

            assertThatThrownBy(() -> inviteService.inviteUser(email, invitedByUserId))
                    .isInstanceOf(CustomException.class)
                    .hasMessageContaining("error.email.invalid");
        }
    }

    @Test
    void verifyToken_returnsRequest_whenTokenIsValidAndPending() {
        String token = "valid-token";
        UserEmailRequest request = UserEmailRequest.builder()
                .token(token)
                .status(Status.PENDING)
                .expiresAt(Instant.now().plus(1, ChronoUnit.HOURS))
                .build();
        when(requestRepo.findByToken(token)).thenReturn(Optional.of(request));

        Optional<UserEmailRequest> result = inviteService.verifyToken(token);

        assertThat(result).isPresent();
        assertThat(result.get().getToken()).isEqualTo(token);
    }

    @Test
    void verifyToken_returnsEmpty_whenTokenIsNotFound() {
        String token = "invalid-token";
        when(requestRepo.findByToken(token)).thenReturn(Optional.empty());

        Optional<UserEmailRequest> result = inviteService.verifyToken(token);

        assertThat(result).isEmpty();
    }

    @Test
    void verifyToken_returnsEmpty_whenTokenIsNotPending() {
        String token = "used-token";
        UserEmailRequest request = UserEmailRequest.builder()
                .token(token)
                .status(Status.USED)
                .expiresAt(Instant.now().plus(1, ChronoUnit.HOURS))
                .build();
        when(requestRepo.findByToken(token)).thenReturn(Optional.of(request));

        Optional<UserEmailRequest> result = inviteService.verifyToken(token);

        assertThat(result).isEmpty();
    }

    @Test
    void verifyToken_returnsEmpty_whenTokenIsExpired() {
        String token = "expired-token";
        UserEmailRequest request = UserEmailRequest.builder()
                .token(token)
                .status(Status.PENDING)
                .expiresAt(Instant.now().minus(1, ChronoUnit.HOURS))
                .build();
        when(requestRepo.findByToken(token)).thenReturn(Optional.of(request));

        Optional<UserEmailRequest> result = inviteService.verifyToken(token);

        assertThat(result).isEmpty();
    }

    @Test
    void markTokenAsUsed_updatesRequestWithUsedStatusAndUserId() {
        UserEmailRequest request = UserEmailRequest.builder()
                .status(Status.PENDING)
                .build();
        Long userId = 1L;

        inviteService.markTokenAsUsed(request, userId);

        assertThat(request.getStatus()).isEqualTo(Status.USED);
        assertThat(request.getUsedAt()).isNotNull();
        assertThat(request.getUserId()).isEqualTo(userId);
        verify(requestRepo).save(request);
    }

    @Test
    void markTokenAsUsed_doesNotThrow_whenRequestIsAlreadyUsed() {
        UserEmailRequest request = UserEmailRequest.builder()
                .status(Status.USED)
                .build();
        Long userId = 1L;

        inviteService.markTokenAsUsed(request, userId);

        assertThat(request.getStatus()).isEqualTo(Status.USED);
        assertThat(request.getUserId()).isEqualTo(userId);
        verify(requestRepo).save(request);
    }
}