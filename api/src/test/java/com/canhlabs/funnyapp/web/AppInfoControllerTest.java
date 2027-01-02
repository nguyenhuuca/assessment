package com.canhlabs.funnyapp.web;

import com.canhlabs.funnyapp.service.user.FeatureFlagService;
import com.canhlabs.funnyapp.utils.AppConstant;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AppInfoControllerTest {

    private final FeatureFlagService flags = mock(FeatureFlagService.class);
    private final AppInfoController controller = new AppInfoController(flags);

    @Test
    void flagOn_envIsStaging() {
        when(flags.isEnabled(AppConstant.Flags.STAGING_ENV, false)).thenReturn(true);

        assertThat(controller.info().getBody().getData()).containsEntry("env", "staging");
    }

    @Test
    void flagOffOrUnreadable_envIsProd() {
        when(flags.isEnabled(AppConstant.Flags.STAGING_ENV, false)).thenReturn(false);

        assertThat(controller.info().getBody().getData()).containsEntry("env", "prod");
    }

    @Test
    void endpointIsPublicGet() {
        assertThat(AppConstant.WebIgnoringConfig.WHITE_LIST_PATH)
                .anyMatch(p -> "/app-info".equals(p.getPath()) && "GET".equals(p.getMethod()));
    }
}
