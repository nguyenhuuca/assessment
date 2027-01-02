package com.canhlabs.funnyapp.service.admin;

import com.canhlabs.funnyapp.dto.admin.AdminAccountDto;
import com.canhlabs.funnyapp.enums.UserRole;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface AdminAccountService {
    /** @param q optional email fragment (case-insensitive contains); null or blank lists all accounts */
    Page<AdminAccountDto> getAccounts(String q, Pageable pageable);
    /** Fresh read of one account; throws ResourceNotFoundException (a 400 on single-row endpoints) when missing. */
    AdminAccountDto getAccount(Long id);
    void updateRole(Long targetId, Long currentUserId, UserRole role);
    void deleteAccount(Long targetId, Long currentUserId);

    /** Sets the target's permission bitmask and revokes their sessions so the new bits apply at next login. */
    AdminAccountDto updatePermissions(Long targetId, Long currentUserId, int permissions);

    /** SUPER_ADMIN only: turns the target's MFA off, wipes the secret and revokes their sessions. */
    void disableMfa(Long targetId, Long currentUserId);
}
