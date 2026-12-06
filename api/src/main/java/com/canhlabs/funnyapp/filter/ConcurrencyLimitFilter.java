package com.canhlabs.funnyapp.filter;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Load shedding: at most {@code app.overload.max-concurrent} requests are processed at once; a request waits up to
 * {@code app.overload.max-wait} for a slot, then gets {@code 503} with {@code Retry-After: 1} straight away.
 * <p>
 * Why: virtual threads accept every request, so above capacity (a cold JVM after a deploy, or a spike) the queue
 * grows until every request is slower than the client timeout, the server burns its single CPU on answers nobody
 * waits for, the heap fills with queued requests, and the app collapses (load test 2026-12-06: errors 2 % at 30 s
 * after a restart, 90 % at 100 s). Bounded, the accepted requests stay fast and the JIT warms up under load.
 * <p>
 * Runs before Spring Security, so a shed request costs almost nothing. Async work (SSE, video streams) releases its
 * slot when the handler returns; async dispatches are not filtered. {@code /actuator} is never shed.
 * {@code max-concurrent <= 0} turns the filter off.
 * <p>
 * In production the main limit is nginx ({@code limit_conn api_conc 200}, server-only config): on one vCPU a request
 * shed here still costs Tomcat parsing and agent work, so this filter is only a safety net above the nginx limit.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class ConcurrencyLimitFilter extends OncePerRequestFilter {

    private static final long LOG_EVERY_NANOS = TimeUnit.SECONDS.toNanos(10);
    /** Same envelope as RestExceptionHandler, so the webapp reads {@code error.code}; it maps SERVER_BUSY to its own text. */
    static final String BUSY_BODY = "{\"status\":\"FAILED\",\"error\":{\"status\":\"SERVICE_UNAVAILABLE\","
            + "\"message\":\"Server busy, please retry\",\"code\":\"SERVER_BUSY\"}}";

    private final Semaphore slots;
    private final long maxWaitNanos;
    private final Counter shedCounter;
    private final AtomicLong shedSinceLog = new AtomicLong();
    private final AtomicLong lastLogNanos = new AtomicLong(System.nanoTime() - LOG_EVERY_NANOS);
    /** Runs before Spring Security's CORS filter, so the 503 adds the CORS headers itself; null in web slice tests. */
    private final CorsConfigurationSource corsSource;

    @Autowired
    public ConcurrencyLimitFilter(@Value("${app.overload.max-concurrent:256}") int maxConcurrent,
                                  @Value("${app.overload.max-wait:1s}") Duration maxWait,
                                  ObjectProvider<MeterRegistry> meterRegistry,
                                  @Qualifier("corsConfigurationSource") ObjectProvider<CorsConfigurationSource> corsSource) {
        // web slice tests have no MeterRegistry
        this(maxConcurrent, maxWait, meterRegistry.getIfAvailable(SimpleMeterRegistry::new), corsSource.getIfAvailable());
    }

    ConcurrencyLimitFilter(int maxConcurrent, Duration maxWait, MeterRegistry meterRegistry,
                           CorsConfigurationSource corsSource) {
        this.slots = maxConcurrent > 0 ? new Semaphore(maxConcurrent) : null;
        this.maxWaitNanos = maxWait.toNanos();
        this.corsSource = corsSource;
        this.shedCounter = Counter.builder("http.server.requests.shed")
                .description("Requests answered 503 by ConcurrencyLimitFilter")
                .register(meterRegistry);
        if (slots != null) {
            Gauge.builder("http.server.requests.inflight", slots, s -> maxConcurrent - s.availablePermits())
                    .description("Requests being processed now (limit app.overload.max-concurrent; nginx limits /api/ at 200)")
                    .register(meterRegistry);
        }
        if (slots != null) {
            log.info("Load shedding: at most {} concurrent requests, wait up to {} ms", maxConcurrent, maxWait.toMillis());
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return slots == null || request.getRequestURI().startsWith("/actuator");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean acquired;
        try {
            acquired = slots.tryAcquire(maxWaitNanos, TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            acquired = false;
        }
        if (!acquired) {
            shed(request, response);
            return;
        }
        try {
            chain.doFilter(request, response);
        } finally {
            slots.release();
        }
    }

    private void shed(HttpServletRequest request, HttpServletResponse response) throws IOException {
        shedCounter.increment();
        shedSinceLog.incrementAndGet();
        long now = System.nanoTime();
        long last = lastLogNanos.get();
        if (now - last >= LOG_EVERY_NANOS && lastLogNanos.compareAndSet(last, now)) {
            log.warn("Overloaded: shed {} request(s) with 503 in the last {} s", shedSinceLog.getAndSet(0),
                    TimeUnit.NANOSECONDS.toSeconds(now - last));
        }
        addCorsHeaders(request, response);
        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        response.setHeader("Retry-After", "1");
        response.setContentType("application/json");
        response.getWriter().write(BUSY_BODY);
    }

    /** Lets the browser read the 503 from an allowed origin; any other origin gets no CORS header (as Spring would). */
    private void addCorsHeaders(HttpServletRequest request, HttpServletResponse response) {
        String origin = request.getHeader("Origin");
        CorsConfiguration cors = corsSource == null || origin == null ? null : corsSource.getCorsConfiguration(request);
        String allowed = cors == null ? null : cors.checkOrigin(origin);
        if (allowed == null) {
            return;
        }
        response.setHeader("Access-Control-Allow-Origin", allowed);
        response.addHeader("Vary", "Origin");
        response.setHeader("Access-Control-Expose-Headers", "Retry-After");
        if (Boolean.TRUE.equals(cors.getAllowCredentials())) {
            response.setHeader("Access-Control-Allow-Credentials", "true");
        }
    }

    /** Free slots right now (tests, diagnostics). */
    int availableSlots() {
        return slots == null ? Integer.MAX_VALUE : slots.availablePermits();
    }
}
