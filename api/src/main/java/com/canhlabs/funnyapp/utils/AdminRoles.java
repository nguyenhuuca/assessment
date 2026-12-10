package com.canhlabs.funnyapp.utils;

import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.enums.UserRole;

/** The one admin check shared by the quota rules, the chat and the analytics tools. */
public final class AdminRoles {

    private AdminRoles() {
    }

    /** True for ADMIN and SUPER_ADMIN; the role comes from the request's JWT user. */
    public static boolean isAdmin(UserDetailDto user) {
        if (user == null) {
            return false;
        }
        String role = user.getRole();
        return UserRole.ADMIN.name().equals(role) || UserRole.SUPER_ADMIN.name().equals(role);
    }
}
