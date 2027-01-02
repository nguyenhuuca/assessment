package com.canhlabs.funnyapp.service.admin;

import com.canhlabs.funnyapp.cache.CredentialsVersionCache;
import com.canhlabs.funnyapp.cache.IncognitoCache;
import com.canhlabs.funnyapp.cache.ReactionSummaryCache;

import com.canhlabs.funnyapp.dto.admin.AdminAccountDto;
import com.canhlabs.funnyapp.entity.User;
import com.canhlabs.funnyapp.enums.Permission;
import com.canhlabs.funnyapp.enums.UserRole;
import com.canhlabs.funnyapp.exception.CustomException;
import com.canhlabs.funnyapp.repo.UserRepo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AdminAccountServiceImplTest {

    @Mock UserRepo userRepo;
    @Mock CredentialsVersionCache credentialsVersionCache;
    @Mock IncognitoCache incognitoCache;
    @Mock ReactionSummaryCache reactionSummaryCache;

    @InjectMocks AdminAccountServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service.injectUserRepo(userRepo);
        service.injectCredentialsVersionCache(credentialsVersionCache);
        service.injectIncognitoCache(incognitoCache);
        service.injectReactionSummaryCache(reactionSummaryCache);
    }

    // ── getAccounts ───────────────────────────────────────────────────────────

    @Test
    void getAccounts_mapsUserToDto() {
        User user = user(1L, "alice@example.com", UserRole.USER, false);
        Pageable pageable = PageRequest.of(0, 20);
        when(userRepo.findAll(pageable)).thenReturn(new PageImpl<>(List.of(user)));

        Page<AdminAccountDto> result = service.getAccounts(null, pageable);

        assertEquals(1, result.getContent().size());
        AdminAccountDto dto = result.getContent().get(0);
        assertEquals(1L, dto.getId());
        assertEquals("alice@example.com", dto.getEmail());
        assertEquals(UserRole.USER, dto.getRole());
        assertFalse(dto.isMfaEnabled());
        assertEquals(0, dto.getPermissions());
    }

    @Test
    void getAccounts_emptyPage_returnsEmptyPage() {
        Pageable pageable = PageRequest.of(0, 20);
        when(userRepo.findAll(pageable)).thenReturn(Page.empty());

        Page<AdminAccountDto> result = service.getAccounts("  ", pageable);

        assertTrue(result.getContent().isEmpty());
    }

    @Test
    void getAccounts_nonBlankQuery_usesSearchWithTrimmedTerm() {
        Pageable pageable = PageRequest.of(0, 20);
        when(userRepo.findByUserNameContainingIgnoreCase("alice", pageable))
                .thenReturn(new PageImpl<>(List.of(user(1L, "alice@example.com", UserRole.USER, false))));

        Page<AdminAccountDto> result = service.getAccounts("  alice ", pageable);

        assertEquals(1, result.getContent().size());
        verify(userRepo, never()).findAll(any(Pageable.class));
    }

    @Test
    void getAccounts_longQuery_isCappedAt100Chars() {
        Pageable pageable = PageRequest.of(0, 20);
        String capped = "a".repeat(100);
        when(userRepo.findByUserNameContainingIgnoreCase(capped, pageable)).thenReturn(Page.empty());

        service.getAccounts("a".repeat(150), pageable);

        verify(userRepo).findByUserNameContainingIgnoreCase(capped, pageable);
    }

    // ── updateRole ────────────────────────────────────────────────────────────

    @Test
    void updateRole_selfTarget_isBadRequestWithKey() {
        assertSelfRejected(
                () -> service.updateRole(42L, 42L, UserRole.USER));
        verify(userRepo, never()).save(any());
    }

    @Test
    void updateRole_userNotFound_throwsIllegalArgumentException() {
        actor(1L, UserRole.SUPER_ADMIN);
        when(userRepo.findById(99L)).thenReturn(Optional.empty());

        assertThrows(com.canhlabs.funnyapp.exception.ResourceNotFoundException.class,
                () -> service.updateRole(99L, 1L, UserRole.ADMIN));
        verify(userRepo, never()).save(any());
    }

    @Test
    void updateRole_superAdminPromotesUserToAdmin() {
        actor(1L, UserRole.SUPER_ADMIN);
        User user = target(10L, UserRole.USER);

        service.updateRole(10L, 1L, UserRole.ADMIN);

        assertEquals(UserRole.ADMIN, user.getRole());
        assertEquals(Permission.ALL_BITS, user.getPermissions());
        verify(userRepo).save(user);
    }

    @Test
    void updateRole_superAdminDemotesAdminToUser() {
        actor(1L, UserRole.SUPER_ADMIN);
        User user = target(10L, UserRole.ADMIN);

        user.setPermissions(Permission.ALL_BITS);
        user.setCredentialsVersion(2);

        service.updateRole(10L, 1L, UserRole.USER);

        assertEquals(UserRole.USER, user.getRole());
        assertEquals(0, user.getPermissions());
        // The JWT still says ADMIN: the demoted account must sign in again
        assertEquals(3, user.getCredentialsVersion());
        verify(credentialsVersionCache).evict(10L);
        verify(userRepo).save(user);
    }

    @Test
    void updateRole_adminCannotAssignAdmin() {
        actor(1L, UserRole.ADMIN);
        target(10L, UserRole.USER);

        assertForbidden(() -> service.updateRole(10L, 1L, UserRole.ADMIN));
        verify(userRepo, never()).save(any());
    }

    @Test
    void updateRole_adminCannotChangeAnotherAdmin() {
        actor(1L, UserRole.ADMIN);
        target(10L, UserRole.ADMIN);

        assertForbidden(() -> service.updateRole(10L, 1L, UserRole.USER));
        verify(userRepo, never()).save(any());
    }

    @Test
    void updateRole_nobodyCanAssignSuperAdmin() {
        actor(1L, UserRole.SUPER_ADMIN);
        target(10L, UserRole.ADMIN);

        assertForbidden(() -> service.updateRole(10L, 1L, UserRole.SUPER_ADMIN));
        verify(userRepo, never()).save(any());
    }

    @Test
    void updateRole_adminCannotTouchSuperAdmin() {
        actor(1L, UserRole.ADMIN);
        target(10L, UserRole.SUPER_ADMIN);

        assertForbidden(() -> service.updateRole(10L, 1L, UserRole.USER));
        verify(userRepo, never()).save(any());
    }

    @Test
    void updateRole_userActorIsForbidden() {
        actor(1L, UserRole.USER);

        assertForbidden(() -> service.updateRole(10L, 1L, UserRole.USER));
        verify(userRepo, never()).save(any());
    }

    // ── deleteAccount ─────────────────────────────────────────────────────────

    @Test
    void deleteAccount_selfTarget_isBadRequestWithKey() {
        assertSelfRejected(
                () -> service.deleteAccount(42L, 42L));
        verify(userRepo, never()).deleteById(any());
    }

    @Test
    void deleteAccount_adminDeletesUser() {
        actor(1L, UserRole.ADMIN);
        target(10L, UserRole.USER);

        service.deleteAccount(10L, 1L);

        verify(userRepo).deleteById(10L);
        verify(incognitoCache).evict(10L);
        verify(reactionSummaryCache).invalidateAll();
    }

    @Test
    void deleteAccount_adminCannotDeleteAdmin() {
        actor(1L, UserRole.ADMIN);
        target(10L, UserRole.ADMIN);

        assertForbidden(() -> service.deleteAccount(10L, 1L));
        verify(userRepo, never()).deleteById(any());
    }

    @Test
    void deleteAccount_superAdminDeletesAdmin() {
        actor(1L, UserRole.SUPER_ADMIN);
        target(10L, UserRole.ADMIN);

        service.deleteAccount(10L, 1L);

        verify(userRepo).deleteById(10L);
    }

    @Test
    void deleteAccount_adminCannotDeleteSuperAdmin() {
        actor(1L, UserRole.ADMIN);
        target(10L, UserRole.SUPER_ADMIN);

        assertForbidden(() -> service.deleteAccount(10L, 1L));
        verify(userRepo, never()).deleteById(any());
    }

    @Test
    void outranks_followsDeclarationOrder() {
        assertTrue(UserRole.SUPER_ADMIN.outranks(UserRole.ADMIN));
        assertTrue(UserRole.ADMIN.outranks(UserRole.USER));
        assertFalse(UserRole.ADMIN.outranks(UserRole.ADMIN));
        assertFalse(UserRole.USER.outranks(UserRole.ADMIN));
        assertFalse(UserRole.SUPER_ADMIN.outranks(null));
    }

    // ── updatePermissions ─────────────────────────────────────────────────────

    @Test
    void updatePermissions_superAdminSetsBitsAndRevokesTargetSessions() {
        actor(1L, UserRole.SUPER_ADMIN);
        User user = target(10L, UserRole.ADMIN);
        user.setCredentialsVersion(3);
        when(userRepo.save(user)).thenReturn(user);

        AdminAccountDto dto = service.updatePermissions(10L, 1L, 0b10001);

        assertEquals(0b10001, user.getPermissions());
        assertEquals(0b10001, dto.getPermissions());
        // The JWT carries permissions: old tokens must stop working
        assertEquals(4, user.getCredentialsVersion());
        verify(credentialsVersionCache).evict(10L);
    }

    @Test
    void updatePermissions_selfTarget_isRejected() {
        assertSelfRejected(() -> service.updatePermissions(1L, 1L, 31));
        verify(userRepo, never()).save(any());
    }

    @Test
    void updatePermissions_unknownBits_areRejected() {
        assertThrows(IllegalArgumentException.class, () -> service.updatePermissions(10L, 1L, 128));
        assertThrows(IllegalArgumentException.class, () -> service.updatePermissions(10L, 1L, -1));
        verify(userRepo, never()).save(any());
    }

    @Test
    void updatePermissions_adminCannotEditAnotherAdmin() {
        actor(1L, UserRole.ADMIN);
        target(10L, UserRole.ADMIN);

        assertForbidden(() -> service.updatePermissions(10L, 1L, 31));
        verify(userRepo, never()).save(any());
        verifyNoInteractions(credentialsVersionCache);
    }

    @Test
    void updatePermissions_adminCanEditUser() {
        actor(1L, UserRole.ADMIN);
        User user = target(10L, UserRole.USER);

        service.updatePermissions(10L, 1L, 1);

        assertEquals(1, user.getPermissions());
        verify(userRepo).save(user);
    }

    @Test
    void updatePermissions_bits32And64AreKnownNow() {
        actor(1L, UserRole.SUPER_ADMIN);
        User user = target(10L, UserRole.CONTRIBUTOR);

        service.updatePermissions(10L, 1L, 96);

        assertEquals(96, user.getPermissions());
        verify(credentialsVersionCache).evict(10L);
    }

    @Test
    void updatePermissions_mask128_justAbove127_isRejected() {
        actor(1L, UserRole.SUPER_ADMIN);
        target(10L, UserRole.CONTRIBUTOR);

        assertThrows(IllegalArgumentException.class, () -> service.updatePermissions(10L, 1L, 128));
        assertThrows(IllegalArgumentException.class, () -> service.updatePermissions(10L, 1L, 127 | 128));
        verify(userRepo, never()).save(any());
    }

    @Test
    void updatePermissions_adminCannotChangeAutopilotBits() {
        actor(1L, UserRole.ADMIN);
        User user = target(10L, UserRole.CONTRIBUTOR);

        assertEquals("error.account.autopilotBits",
                assertThrows(CustomException.class, () -> service.updatePermissions(10L, 1L, 32)).getMessage());
        assertEquals(0, user.getPermissions());
        verify(userRepo, never()).save(any());
    }

    @Test
    void updatePermissions_adminCannotRevokeAutopilotBits() {
        actor(1L, UserRole.ADMIN);
        User user = target(10L, UserRole.CONTRIBUTOR);
        user.setPermissions(96);

        assertForbidden(() -> service.updatePermissions(10L, 1L, 0));
        assertEquals(96, user.getPermissions());
    }

    @Test
    void updatePermissions_adminEditsOtherBitsKeepingAutopilotBits() {
        actor(1L, UserRole.ADMIN);
        User user = target(10L, UserRole.CONTRIBUTOR);
        user.setPermissions(32);

        service.updatePermissions(10L, 1L, 32 | Permission.READ.getBit());

        assertEquals(33, user.getPermissions());
        verify(userRepo).save(user);
    }

    @Test
    void updatePermissions_autopilotBitOnUser_isBadRequest() {
        actor(1L, UserRole.SUPER_ADMIN);
        User user = target(10L, UserRole.USER);

        CustomException e = assertThrows(CustomException.class, () -> service.updatePermissions(10L, 1L, 32));
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatus());
        assertEquals(0, user.getPermissions());
        verify(userRepo, never()).save(any());
    }

    @Test
    void updatePermissions_superAdminGrantsAutopilotToAdmin() {
        actor(1L, UserRole.SUPER_ADMIN);
        User user = target(10L, UserRole.ADMIN);
        user.setPermissions(31);

        service.updatePermissions(10L, 1L, 31 | 64);

        assertEquals(95, user.getPermissions());
    }

    @Test
    void updateRole_adminAssignsAndRemovesContributor() {
        actor(1L, UserRole.ADMIN);
        User user = target(10L, UserRole.USER);

        service.updateRole(10L, 1L, UserRole.CONTRIBUTOR);
        assertEquals(UserRole.CONTRIBUTOR, user.getRole());
        assertEquals(0, user.getPermissions());

        service.updateRole(10L, 1L, UserRole.USER);
        assertEquals(UserRole.USER, user.getRole());
    }

    @Test
    void updateRole_contributorKeepsAutopilotBitsWhenPromotedToAdmin() {
        actor(1L, UserRole.SUPER_ADMIN);
        User user = target(10L, UserRole.CONTRIBUTOR);
        user.setPermissions(32);
        user.setCredentialsVersion(1);

        service.updateRole(10L, 1L, UserRole.ADMIN);

        assertEquals(63, user.getPermissions());
        assertEquals(2, user.getCredentialsVersion());
    }

    @Test
    void updateRole_adminDemotedToContributorKeepsOnlyAutopilotBits() {
        actor(1L, UserRole.SUPER_ADMIN);
        User user = target(10L, UserRole.ADMIN);
        user.setPermissions(31 | 64);

        service.updateRole(10L, 1L, UserRole.CONTRIBUTOR);

        assertEquals(64, user.getPermissions());
    }

    @Test
    void updateRole_contributorDemotedToUserLosesAutopilotBits() {
        actor(1L, UserRole.SUPER_ADMIN);
        User user = target(10L, UserRole.CONTRIBUTOR);
        user.setPermissions(64);

        service.updateRole(10L, 1L, UserRole.USER);

        assertEquals(0, user.getPermissions());
    }

    @Test
    void updateRole_userPromotedToContributorGetsNoBits() {
        actor(1L, UserRole.SUPER_ADMIN);
        User user = target(10L, UserRole.USER);

        service.updateRole(10L, 1L, UserRole.CONTRIBUTOR);

        assertEquals(0, user.getPermissions());
    }

    @Test
    void updateRole_adminCannotAssignAdminToContributor() {
        actor(1L, UserRole.ADMIN);
        target(10L, UserRole.CONTRIBUTOR);

        assertForbidden(() -> service.updateRole(10L, 1L, UserRole.ADMIN));
        verify(userRepo, never()).save(any());
    }

    // ── disableMfa ────────────────────────────────────────────────────────────

    private User mfaTarget(Long id, UserRole role, boolean mfaOn) {
        User u = target(id, role);
        u.setMfaEnabled(mfaOn);
        u.setMfaSecret(mfaOn ? "SECRET" : null);
        u.setCredentialsVersion(1);
        return u;
    }

    @Test
    void disableMfa_superAdminClearsSecretRevokesSessionsAndEvictsCache() {
        actor(1L, UserRole.SUPER_ADMIN);
        User user = mfaTarget(10L, UserRole.ADMIN, true);

        service.disableMfa(10L, 1L);

        assertFalse(user.isMfaEnabled());
        assertNull(user.getMfaSecret());
        assertEquals(2, user.getCredentialsVersion());
        verify(userRepo).save(user);
        verify(credentialsVersionCache).evict(10L);
    }

    @Test
    void disableMfa_nonSuperAdmin_isForbiddenWithKey() {
        actor(1L, UserRole.ADMIN);
        User user = mfaTarget(10L, UserRole.USER, true);

        CustomException e = assertThrows(CustomException.class, () -> service.disableMfa(10L, 1L));

        assertEquals(HttpStatus.FORBIDDEN, e.getStatus());
        assertEquals("error.account.superAdminOnly", e.getMessageKey());
        assertTrue(user.isMfaEnabled());
        verify(userRepo, never()).save(any());
    }

    @Test
    void disableMfa_selfTarget_isRejected() {
        assertSelfRejected(() -> service.disableMfa(1L, 1L));
        verify(userRepo, never()).save(any());
    }

    @Test
    void disableMfa_outrankedTarget_isForbidden() {
        actor(1L, UserRole.SUPER_ADMIN);
        mfaTarget(10L, UserRole.SUPER_ADMIN, true);

        CustomException e = assertThrows(CustomException.class, () -> service.disableMfa(10L, 1L));

        assertEquals(HttpStatus.FORBIDDEN, e.getStatus());
        assertEquals("error.account.outranked", e.getMessageKey());
        verify(userRepo, never()).save(any());
    }

    @Test
    void disableMfa_targetNotFound_throws() {
        actor(1L, UserRole.SUPER_ADMIN);
        when(userRepo.findById(99L)).thenReturn(Optional.empty());

        assertThrows(com.canhlabs.funnyapp.exception.ResourceNotFoundException.class,
                () -> service.disableMfa(99L, 1L));
        verify(userRepo, never()).save(any());
    }

    @Test
    void disableMfa_alreadyOff_isConflict() {
        actor(1L, UserRole.SUPER_ADMIN);
        mfaTarget(10L, UserRole.USER, false);

        CustomException e = assertThrows(CustomException.class, () -> service.disableMfa(10L, 1L));

        assertEquals(HttpStatus.CONFLICT, e.getStatus());
        assertEquals("error.account.mfaNotEnabled", e.getMessageKey());
        verify(userRepo, never()).save(any());
        verify(credentialsVersionCache, never()).evict(any());
    }

    private void actor(Long id, UserRole role) {
        when(userRepo.findById(id)).thenReturn(Optional.of(user(id, "actor@example.com", role, false)));
    }

    private User target(Long id, UserRole role) {
        User u = user(id, "target@example.com", role, false);
        when(userRepo.findById(id)).thenReturn(Optional.of(u));
        return u;
    }

    private static void assertSelfRejected(org.junit.jupiter.api.function.Executable call) {
        CustomException e = assertThrows(CustomException.class, call);
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatus());
        assertEquals("error.account.self", e.getMessageKey());
    }

    private static void assertForbidden(org.junit.jupiter.api.function.Executable call) {
        CustomException e = assertThrows(CustomException.class, call);
        assertEquals(HttpStatus.FORBIDDEN, e.getStatus());
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private static User user(Long id, String email, UserRole role, boolean mfaEnabled) {
        User u = new User();
        u.setId(id);
        u.setUserName(email);
        u.setRole(role);
        u.setMfaEnabled(mfaEnabled);
        return u;
    }
}
