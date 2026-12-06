package com.canhlabs.funnyapp.aop;

import com.canhlabs.funnyapp.exception.RateLimitExceededException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.Signature;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Aspect
@Component
@Slf4j
public class RateLimitAspect {

    private final SlidingWindowRateLimiter limiter;
    private final LoadTestBypass bypass;

    /** No load-test bypass (tests that build the aspect by hand). */
    public RateLimitAspect(SlidingWindowRateLimiter limiter) {
        this(limiter, LoadTestBypass.none());
    }

    @Autowired
    public RateLimitAspect(SlidingWindowRateLimiter limiter, LoadTestBypass bypass) {
        this.limiter = limiter;
        this.bypass = bypass;
    }


    /**
     * Aspect to enforce rate limiting on methods annotated with @RateLimited.
     * Limits requests based on user authentication or IP address.
     */
    @Around("@annotation(rateLimited)")
    public Object rateLimit(ProceedingJoinPoint joinPoint, RateLimited rateLimited) throws Throwable {
        HttpServletRequest request = ((ServletRequestAttributes) RequestContextHolder.getRequestAttributes()).getRequest();
        if (bypass.matches(request)) {
            return joinPoint.proceed();
        }
        String clientKey = getClientKey(request, joinPoint);
        // Per handler method, not per concrete URI: /videos/1/comments and /videos/2/comments share one budget
        Signature signature = joinPoint.getSignature();
        String apiKey = signature.getDeclaringTypeName() + "#" + signature.getName();

        boolean allowed = limiter.allowRequest(
                clientKey,
                apiKey,
                rateLimited.permit(),
                rateLimited.windowInSeconds() * 1000L
        );

        if (!allowed) {
            log.warn("Rate limit exceeded for client={}, api={}, uri={}", clientKey, apiKey, request.getRequestURI());
            throw new RateLimitExceededException("Rate limit exceeded. Please try again later.");
        }

        return joinPoint.proceed();
    }

    private String getClientKey(HttpServletRequest request, ProceedingJoinPoint joinPoint) {
        // get user if authenticated, else use IP address. The anonymous token reports isAuthenticated() = true,
        // so without the instanceof check every guest would share one "USER:anonymousUser" bucket
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
            return "USER:" + auth.getName();
        }
        return "IP:" + request.getRemoteAddr();
    }
}
