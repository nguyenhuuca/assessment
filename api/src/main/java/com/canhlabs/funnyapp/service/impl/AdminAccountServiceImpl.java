package com.canhlabs.funnyapp.service.impl;

import com.canhlabs.funnyapp.cache.CredentialsVersionCache;
import com.canhlabs.funnyapp.cache.IncognitoCache;
import com.canhlabs.funnyapp.cache.ReactionSummaryCache;
import com.canhlabs.funnyapp.dto.admin.AdminAccountDto;
import com.canhlabs.funnyapp.entity.User;
import com.canhlabs.funnyapp.enums.Permission;
import com.canhlabs.funnyapp.enums.UserRole;
import com.canhlabs.funnyapp.exception.CustomException;
import com.canhlabs.funnyapp.exception.ResourceNotFoundException;
import com.canhlabs.funnyapp.repo.UserRepo;
import com.canhlabs.funnyapp.service.AdminAccountService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class AdminAccountServiceImpl implements AdminAccountService {

    private static final int MAX_QUERY_LENGTH = 100;

    private UserRepo userRepo;
    private CredentialsVersionCache credentialsVersionCache;
    private IncognitoCache incognitoCache;
    private ReactionSummaryCache reactionSummaryCache;

    @Autowired
    public void injectReactionSummaryCache(ReactionSummaryCache reactionSummaryCache) {
        this.reactionSummaryCache = reactionSummaryCache;
    }

    @Autowired
    public void injectIncognitoCache(IncognitoCache incognitoCache) {
        this.incognitoCache = incognitoCache;
    }

    @Autowired
    public void injectUserRepo(UserRepo userRepo) {
        this.userRepo = userRepo;
    }

    @Autowired
    public void injectCredentialsVersionCache(CredentialsVersionCache credentialsVersionCache) {
        this.credentialsVersionCache = credentialsVersionCache;
    }

    @Override
    public Page<AdminAccountDto> getAccounts(String q, Pageable pageable) {
        if (q == null || q.isBlank()) {
            return userRepo.findAll(pageable).map(this::toDto);
        }
        String term = q.trim();
        if (term.length() > MAX_QUERY_LENGTH) {
            term = term.substring(0, MAX_QUERY_LENGTH);
        }
        return userRepo.findByUserNameContainingIgnoreCase(term, pageable).map(this::toDto);
    }

    @Override
    public AdminAccountDto getAccount(Long id) {
        return userRepo.findById(id).map(this::toDto)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + id));
    }

    @Override
    public void updateRole(Long targetId, Long currentUserId, UserRole role) {
        if (targetId.equals(currentUserId)) {
            throw selfError();
        }
        UserRole actorRole = actorRole(currentUserId);
        if (!actorRole.outranks(role)) {
            throw forbidden("error.account.roleTooHigh");
        }
        User user = userRepo.findById(targetId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + targetId));
        requireOutranks(actorRole, user);
        // Autopilot grants survive CONTRIBUTOR <-> ADMIN moves and are dropped for USER (ADR-0030 BR-7)
        int keptAutopilot = role == UserRole.USER ? 0 : user.getPermissions() & Permission.AUTOPILOT_BITS;
        user.setRole(role);
        user.setPermissions(role.defaultPermissions() | keptAutopilot);
        revokeSessions(user);
        userRepo.save(user);
        credentialsVersionCache.evict(targetId);
        log.info("Role of user id={} set to {} (permissions {}) by user id={}", targetId, role, user.getPermissions(), currentUserId);
    }

    @Override
    public void deleteAccount(Long targetId, Long currentUserId) {
        if (targetId.equals(currentUserId)) {
            throw selfError();
        }
        UserRole actorRole = actorRole(currentUserId);
        User user = userRepo.findById(targetId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + targetId));
        requireOutranks(actorRole, user);
        userRepo.deleteById(targetId);
        incognitoCache.evict(targetId);
        reactionSummaryCache.invalidateAll();
    }

    @Override
    public AdminAccountDto updatePermissions(Long targetId, Long currentUserId, int permissions) {
        if (targetId.equals(currentUserId)) {
            throw selfError();
        }
        if ((permissions & ~(Permission.ALL_BITS | Permission.AUTOPILOT_BITS)) != 0) {
            throw new IllegalArgumentException("Unknown permission bits: " + permissions);
        }
        UserRole actorRole = actorRole(currentUserId);
        User user = userRepo.findById(targetId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + targetId));
        requireOutranks(actorRole, user);
        requireAutopilotRules(actorRole, user, permissions);
        user.setPermissions(permissions);
        revokeSessions(user);
        User saved = userRepo.save(user);
        credentialsVersionCache.evict(targetId);
        log.info("Permissions of user id={} set to {} by user id={}", targetId, permissions, currentUserId);
        return toDto(saved != null ? saved : user);
    }

    @Override
    public void disableMfa(Long targetId, Long currentUserId) {
        if (targetId.equals(currentUserId)) {
            throw selfError();
        }
        UserRole actorRole = actorRole(currentUserId);
        if (actorRole != UserRole.SUPER_ADMIN) {
            throw forbidden("error.account.superAdminOnly");
        }
        User user = userRepo.findById(targetId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + targetId));
        requireOutranks(actorRole, user);
        if (!user.isMfaEnabled()) {
            throw CustomException.of(HttpStatus.CONFLICT, 0, "error.account.mfaNotEnabled");
        }
        user.setMfaEnabled(false);
        user.setMfaSecret(null);
        revokeSessions(user);
        userRepo.save(user);
        credentialsVersionCache.evict(targetId);
        log.info("MFA of user id={} disabled by user id={}", targetId, currentUserId);
    }

    /** Only the SUPER_ADMIN changes the autopilot bits, and only CONTRIBUTOR/ADMIN accounts may hold them (BR-5, BR-6). */
    private static void requireAutopilotRules(UserRole actorRole, User target, int permissions) {
        int requested = permissions & Permission.AUTOPILOT_BITS;
        if (actorRole != UserRole.SUPER_ADMIN && requested != (target.getPermissions() & Permission.AUTOPILOT_BITS)) {
            throw forbidden("error.account.autopilotBits");
        }
        if (requested != 0 && target.getRole() == UserRole.USER) {
            throw CustomException.of(HttpStatus.BAD_REQUEST, 0, "error.account.autopilotRole");
        }
    }

    /** Role and permissions travel in the JWT: bump credentials_version so older tokens stop working now. */
    private static void revokeSessions(User user) {
        user.setCredentialsVersion(user.getCredentialsVersion() + 1);
    }

    /** Read from the DB, not the JWT: a token issued before a demotion still carries the old role. */
    private UserRole actorRole(Long currentUserId) {
        return userRepo.findById(currentUserId)
                .map(User::getRole)
                .orElseThrow(() -> forbidden("error.account.actorNotFound"));
    }

    private static void requireOutranks(UserRole actorRole, User target) {
        if (!actorRole.outranks(target.getRole())) {
            throw forbidden("error.account.outranked");
        }
    }

    private static CustomException forbidden(String messageKey) {
        return CustomException.of(HttpStatus.FORBIDDEN, 0, messageKey);
    }

    private static CustomException selfError() {
        return CustomException.of(HttpStatus.BAD_REQUEST, 0, "error.account.self");
    }

    private AdminAccountDto toDto(User u) {
        return AdminAccountDto.builder()
                .id(u.getId())
                .email(u.getUserName())
                .role(u.getRole())
                .mfaEnabled(u.isMfaEnabled())
                .permissions(u.getPermissions())
                .createdAt(u.getCreatedAt())
                .build();
    }
}
