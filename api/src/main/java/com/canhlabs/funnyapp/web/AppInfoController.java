package com.canhlabs.funnyapp.web;

import com.canhlabs.funnyapp.dto.webapi.ResultObjectInfo;
import com.canhlabs.funnyapp.enums.ResultStatus;
import com.canhlabs.funnyapp.service.user.FeatureFlagService;
import com.canhlabs.funnyapp.utils.AppConstant;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Public app facts for the UI shell. The environment comes from the Harness flag {@code staging_env_enabled}. */
@RestController
@RequestMapping(AppConstant.API.BASE_URL + "/app-info")
public class AppInfoController {

    static final String STAGING = "staging";
    static final String PROD = "prod";

    private final FeatureFlagService featureFlagService;

    public AppInfoController(FeatureFlagService featureFlagService) {
        this.featureFlagService = featureFlagService;
    }

    @Operation(summary = "App info", description = "Public. {env} is staging when the staging_env_enabled flag is on, "
            + "otherwise prod (also when the flag cannot be read).")
    @GetMapping
    public ResponseEntity<ResultObjectInfo<Map<String, String>>> info() {
        boolean staging = featureFlagService.isEnabled(AppConstant.Flags.STAGING_ENV, false);
        return ResponseEntity.ok(ResultObjectInfo.<Map<String, String>>builder()
                .status(ResultStatus.SUCCESS)
                .data(Map.of("env", staging ? STAGING : PROD))
                .build());
    }
}
