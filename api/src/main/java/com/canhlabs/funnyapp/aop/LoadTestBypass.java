package com.canhlabs.funnyapp.aop;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Client IPs that skip the per-client abuse guards ({@code @RateLimited} and the view de-duplication) so a load
 * test from one machine reaches the database. Set {@code app.loadtest.bypass-ips} (env {@code LOADTEST_BYPASS_IPS},
 * comma separated) only for the duration of a test; empty (the default) changes nothing.
 * The IP is {@link HttpServletRequest#getRemoteAddr()}, which Tomcat's remote-IP valve resolves from the proxy chain.
 */
@Slf4j
@Component
public class LoadTestBypass {

    private final Set<String> ips;

    @Autowired
    public LoadTestBypass(@Value("${app.loadtest.bypass-ips:}") String csv) {
        this.ips = csv == null ? Set.of() : Arrays.stream(csv.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toUnmodifiableSet());
        if (!ips.isEmpty()) {
            log.warn("LOAD TEST MODE: rate limits and view de-duplication are bypassed for {} IP(s). "
                    + "Clear LOADTEST_BYPASS_IPS after the test.", ips.size());
        }
    }

    /** No bypass at all (tests and code paths built without Spring). */
    public static LoadTestBypass none() {
        return new LoadTestBypass("");
    }

    public boolean matches(HttpServletRequest request) {
        return !ips.isEmpty() && request != null && ips.contains(request.getRemoteAddr());
    }
}
