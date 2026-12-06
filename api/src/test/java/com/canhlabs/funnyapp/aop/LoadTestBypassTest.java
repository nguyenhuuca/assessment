package com.canhlabs.funnyapp.aop;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.Signature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LoadTestBypassTest {

    @AfterEach
    void clear() {
        RequestContextHolder.resetRequestAttributes();
    }

    private static MockHttpServletRequest from(String ip) {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr(ip);
        return req;
    }

    @Test
    void emptyOrBlankConfig_matchesNobody() {
        assertThat(LoadTestBypass.none().matches(from("1.2.3.4"))).isFalse();
        assertThat(new LoadTestBypass(" , ").matches(from("1.2.3.4"))).isFalse();
        assertThat(new LoadTestBypass(null).matches(from("1.2.3.4"))).isFalse();
        assertThat(new LoadTestBypass("1.2.3.4").matches(null)).isFalse();
    }

    @Test
    void listedIp_matches_otherIpDoesNot() {
        LoadTestBypass bypass = new LoadTestBypass(" 1.2.3.4 ,5.6.7.8");
        assertThat(bypass.matches(from("1.2.3.4"))).isTrue();
        assertThat(bypass.matches(from("5.6.7.8"))).isTrue();
        assertThat(bypass.matches(from("9.9.9.9"))).isFalse();
    }

    @Test
    void rateLimitAspect_bypassedIp_skipsTheLimiter() throws Throwable {
        SlidingWindowRateLimiter limiter = mock(SlidingWindowRateLimiter.class);
        RateLimitAspect aspect = new RateLimitAspect(limiter, new LoadTestBypass("1.2.3.4"));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(from("1.2.3.4")));
        ProceedingJoinPoint pjp = mock(ProceedingJoinPoint.class);
        when(pjp.proceed()).thenReturn("ok");

        Object result = aspect.rateLimit(pjp, mock(RateLimited.class));

        assertThat(result).isEqualTo("ok");
        verify(limiter, never()).allowRequest(anyString(), anyString(), anyInt(), anyLong());
    }

    @Test
    void rateLimitAspect_otherIp_stillLimited() throws Throwable {
        SlidingWindowRateLimiter limiter = mock(SlidingWindowRateLimiter.class);
        when(limiter.allowRequest(anyString(), anyString(), anyInt(), anyLong())).thenReturn(true);
        RateLimitAspect aspect = new RateLimitAspect(limiter, new LoadTestBypass("1.2.3.4"));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(from("9.9.9.9")));
        ProceedingJoinPoint pjp = mock(ProceedingJoinPoint.class);
        Signature sig = mock(Signature.class);
        when(sig.getDeclaringTypeName()).thenReturn("X");
        when(sig.getName()).thenReturn("y");
        when(pjp.getSignature()).thenReturn(sig);
        when(pjp.proceed()).thenReturn("ok");
        RateLimited rl = mock(RateLimited.class);
        when(rl.permit()).thenReturn(10);
        when(rl.windowInSeconds()).thenReturn(60);

        aspect.rateLimit(pjp, rl);

        verify(limiter).allowRequest("IP:9.9.9.9", "X#y", 10, 60_000L);
    }
}
