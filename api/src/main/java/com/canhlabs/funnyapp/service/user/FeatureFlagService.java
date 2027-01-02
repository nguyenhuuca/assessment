package com.canhlabs.funnyapp.service.user;

public interface FeatureFlagService {
    boolean isEnabled(String flag, boolean defaultValue);
}
