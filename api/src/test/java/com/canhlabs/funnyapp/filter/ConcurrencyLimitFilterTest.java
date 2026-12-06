package com.canhlabs.funnyapp.filter;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class ConcurrencyLimitFilterTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    private static MockHttpServletRequest get(String uri) {
        return new MockHttpServletRequest("GET", uri);
    }

    @Test
    void underTheLimit_passesThroughAndReleasesTheSlot() throws Exception {
        ConcurrencyLimitFilter filter = new ConcurrencyLimitFilter(2, Duration.ofMillis(10), registry, null);
        FilterChain chain = mock(FilterChain.class);
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(get("/v1/funny-app/video-stream/list"), res, chain);

        verify(chain).doFilter(any(), any());
        assertThat(res.getStatus()).isEqualTo(200);
        assertThat(filter.availableSlots()).isEqualTo(2);
    }

    @Test
    void allSlotsBusy_shedsWith503AndRetryAfter() throws Exception {
        ConcurrencyLimitFilter filter = new ConcurrencyLimitFilter(1, Duration.ofMillis(20), registry, null);
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread holder = Thread.ofVirtual().start(() -> {
            try {
                filter.doFilter(get("/a"), new MockHttpServletResponse(), (rq, rs) -> {
                    inside.countDown();
                    try {
                        release.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();

        FilterChain chain = mock(FilterChain.class);
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(get("/b"), res, chain);

        verify(chain, never()).doFilter(any(), any());
        assertThat(res.getStatus()).isEqualTo(503);
        assertThat(res.getHeader("Retry-After")).isEqualTo("1");
        assertThat(res.getContentAsString()).isEqualTo(ConcurrencyLimitFilter.BUSY_BODY).contains("\"code\":\"SERVER_BUSY\"");
        assertThat(res.getHeader("Access-Control-Allow-Origin")).isNull(); // no CORS source in this test
        assertThat(registry.counter("http.server.requests.shed").count()).isEqualTo(1.0);

        release.countDown();
        holder.join(5000);
        assertThat(filter.availableSlots()).isEqualTo(1);
    }

    @Test
    void waitsForASlotFreedWithinMaxWait() throws Exception {
        ConcurrencyLimitFilter filter = new ConcurrencyLimitFilter(1, Duration.ofSeconds(5), registry, null);
        CountDownLatch inside = new CountDownLatch(1);
        Thread holder = Thread.ofVirtual().start(() -> {
            try {
                filter.doFilter(get("/a"), new MockHttpServletResponse(), (rq, rs) -> {
                    inside.countDown();
                    try {
                        Thread.sleep(100);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(get("/b"), new MockHttpServletResponse(), chain);

        verify(chain).doFilter(any(), any());
        holder.join(5000);
    }

    @Test
    void chainThrows_slotIsStillReleased() throws Exception {
        ConcurrencyLimitFilter filter = new ConcurrencyLimitFilter(1, Duration.ofMillis(10), registry, null);
        FilterChain chain = mock(FilterChain.class);
        doThrow(new RuntimeException("boom")).when(chain).doFilter(any(), any());

        try {
            filter.doFilter(get("/a"), new MockHttpServletResponse(), chain);
        } catch (RuntimeException expected) {
            // propagated as before
        }

        assertThat(filter.availableSlots()).isEqualTo(1);
    }

    @Test
    void springConstructor_withoutMeterRegistry_stillWorks() throws Exception {
        @SuppressWarnings("unchecked")
        org.springframework.beans.factory.ObjectProvider<io.micrometer.core.instrument.MeterRegistry> none =
                mock(org.springframework.beans.factory.ObjectProvider.class);
        org.mockito.Mockito.when(none.getIfAvailable(any(java.util.function.Supplier.class)))
                .thenAnswer(inv -> ((java.util.function.Supplier<?>) inv.getArgument(0)).get());
        @SuppressWarnings("unchecked")
        org.springframework.beans.factory.ObjectProvider<org.springframework.web.cors.CorsConfigurationSource> noCors =
                mock(org.springframework.beans.factory.ObjectProvider.class);
        ConcurrencyLimitFilter filter = new ConcurrencyLimitFilter(3, Duration.ofMillis(10), none, noCors);
        assertThat(filter.availableSlots()).isEqualTo(3);
    }

    @Test
    void actuatorIsNeverShed() throws Exception {
        ConcurrencyLimitFilter filter = new ConcurrencyLimitFilter(1, Duration.ofMillis(10), registry, null);
        assertThat(filter.shouldNotFilter(get("/actuator/health/liveness"))).isTrue();
        assertThat(filter.shouldNotFilter(get("/v1/funny-app/video-stream/list"))).isFalse();
    }

    @Test
    void zeroLimit_turnsTheFilterOff() throws Exception {
        ConcurrencyLimitFilter filter = new ConcurrencyLimitFilter(0, Duration.ofMillis(10), registry, null);
        assertThat(filter.shouldNotFilter(get("/v1/funny-app/video-stream/list"))).isTrue();
        assertThat(filter.availableSlots()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    void interruptedWhileWaiting_isShed() throws Exception {
        ConcurrencyLimitFilter filter = new ConcurrencyLimitFilter(1, Duration.ofSeconds(5), registry, null);
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread holder = Thread.ofVirtual().start(() -> {
            try {
                filter.doFilter(get("/a"), new MockHttpServletResponse(), (rq, rs) -> {
                    inside.countDown();
                    try {
                        release.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();
        MockHttpServletResponse res = new MockHttpServletResponse();

        Thread.currentThread().interrupt();
        filter.doFilter(get("/b"), res, mock(FilterChain.class));

        assertThat(Thread.interrupted()).isTrue();
        assertThat(res.getStatus()).isEqualTo(503);
        release.countDown();
        holder.join(5000);
    }

    private static final class Holder implements AutoCloseable {
        final CountDownLatch inside = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final Thread thread;

        Holder(ConcurrencyLimitFilter filter) throws InterruptedException {
            thread = Thread.ofVirtual().start(() -> {
                try {
                    filter.doFilter(get("/a"), new MockHttpServletResponse(), (rq, rs) -> {
                        inside.countDown();
                        try {
                            release.await(5, TimeUnit.SECONDS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    });
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();
        }

        @Override
        public void close() throws InterruptedException {
            release.countDown();
            thread.join(5000);
        }
    }

    @Test
    void shed503_carriesCorsHeadersForAnAllowedOrigin() throws Exception {
        org.springframework.web.cors.CorsConfiguration cors = new org.springframework.web.cors.CorsConfiguration();
        cors.setAllowedOriginPatterns(java.util.List.of("https://*.canh-labs.com"));
        cors.setAllowedMethods(java.util.List.of("GET"));
        ConcurrencyLimitFilter filter = new ConcurrencyLimitFilter(1, Duration.ofMillis(20), registry, rq -> cors);
        try (Holder ignored = new Holder(filter)) {
            MockHttpServletRequest req = get("/v1/funny-app/video-stream/list");
            req.addHeader("Origin", "https://funnyapp.canh-labs.com");
            MockHttpServletResponse res = new MockHttpServletResponse();

            filter.doFilter(req, res, mock(FilterChain.class));

            assertThat(res.getStatus()).isEqualTo(503);
            assertThat(res.getHeader("Access-Control-Allow-Origin")).isEqualTo("https://funnyapp.canh-labs.com");
            assertThat(res.getHeader("Access-Control-Expose-Headers")).isEqualTo("Retry-After");
            assertThat(res.getHeader("Access-Control-Allow-Credentials")).isNull();
            assertThat(res.getContentAsString()).contains("SERVER_BUSY");
        }
    }

    @Test
    void shed503_otherOrigin_getsNoCorsHeaders() throws Exception {
        org.springframework.web.cors.CorsConfiguration cors = new org.springframework.web.cors.CorsConfiguration();
        cors.setAllowedOriginPatterns(java.util.List.of("https://*.canh-labs.com"));
        ConcurrencyLimitFilter filter = new ConcurrencyLimitFilter(1, Duration.ofMillis(20), registry, rq -> cors);
        try (Holder ignored = new Holder(filter)) {
            MockHttpServletRequest req = get("/x");
            req.addHeader("Origin", "https://evil.example");
            MockHttpServletResponse res = new MockHttpServletResponse();

            filter.doFilter(req, res, mock(FilterChain.class));

            assertThat(res.getStatus()).isEqualTo(503);
            assertThat(res.getHeader("Access-Control-Allow-Origin")).isNull();
        }
    }

    @Test
    void inflightGauge_countsRequestsInProgress() throws Exception {
        ConcurrencyLimitFilter filter = new ConcurrencyLimitFilter(4, Duration.ofMillis(20), registry, null);
        assertThat(registry.get("http.server.requests.inflight").gauge().value()).isZero();
        try (Holder ignored = new Holder(filter)) {
            assertThat(registry.get("http.server.requests.inflight").gauge().value()).isEqualTo(1.0);
        }
        assertThat(registry.get("http.server.requests.inflight").gauge().value()).isZero();
    }
}
