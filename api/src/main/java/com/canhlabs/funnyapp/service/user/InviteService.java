package com.canhlabs.funnyapp.service.user;

import com.canhlabs.funnyapp.entity.UserEmailRequest;

import java.util.Optional;

public interface InviteService {
    /**
     * Send link join system
     */
    void inviteUser(String email, Long invitedByUserId);

    /**
     * Authenticate token from magic link
     */
    Optional<UserEmailRequest> verifyToken(String token);

    /**
     * Mart token was used
     */
    void markTokenAsUsed(UserEmailRequest request, Long userId);
}
