package com.canhlabs.funnyapp.startup;

import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.config.JsonMappers;
import com.canhlabs.funnyapp.dto.video.VideoDto;
import com.canhlabs.funnyapp.service.video.HlsPlaybackService;
import com.canhlabs.funnyapp.service.payment.PaymentOrderService;
import com.canhlabs.funnyapp.service.video.StreamVideoService;
import com.canhlabs.funnyapp.service.collection.VideoCollectionService;
import com.canhlabs.funnyapp.service.video.VideoReactionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.server.WebServer;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.SmartLifecycle;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Constructor;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WarmUpLifecycleTest {

    private StreamVideoService stream;
    private VideoCollectionService collections;
    private VideoReactionService reactions;
    private HlsPlaybackService hls;
    private PaymentOrderService payments;
    private AppProperties props;

    @BeforeEach
    void setUp() {
        stream = mock(StreamVideoService.class);
        collections = mock(VideoCollectionService.class);
        reactions = mock(VideoReactionService.class);
        hls = mock(HlsPlaybackService.class);
        payments = mock(PaymentOrderService.class);
        props = new AppProperties();
        props.getWarmup().setRounds(2);
        props.getWarmup().setMaxDuration(Duration.ofSeconds(30));
        when(hls.findPlaylist(anyString())).thenReturn(Optional.empty());
    }

    private WarmUpLifecycle lifecycle() {
        return new WarmUpLifecycle(stream, collections, reactions, hls, payments, JsonMappers.create(), props);
    }

    private static List<VideoDto> feed(int n) {
        List<VideoDto> list = new ArrayList<>();
        for (long i = 1; i <= n; i++) {
            list.add(VideoDto.builder().id(i).fileId("f" + i).title("t" + i).build());
        }
        return list;
    }

    @Test
    void callsEveryTargetAndTakesTopTenIdsFromTheFeed() {
        when(stream.getVideosToStream()).thenReturn(feed(15));
        WarmUpLifecycle warmUp = lifecycle();

        warmUp.start();

        assertTrue(warmUp.isRunning());
        // first pass + 2 rounds
        verify(stream, times(3)).getVideosToStream();
        verify(collections, times(3)).getPublic();
        verify(payments, times(3)).isOrderingEnabled();
        for (long id = 1; id <= 10; id++) {
            verify(reactions, times(3)).getSummary(id);
            verify(hls, times(3)).findPlaylist("f" + id);
        }
        verify(reactions, never()).getSummary(11L);
        verify(hls, never()).findPlaylist("f11");
    }

    @Test
    void failingTargetsAreLoggedAndTheRestStillRun() {
        when(stream.getVideosToStream()).thenReturn(feed(2));
        when(collections.getPublic()).thenThrow(new IllegalStateException("db down"));
        when(reactions.getSummary(anyLong())).thenThrow(new IllegalStateException("boom"));
        when(hls.findPlaylist(anyString())).thenThrow(new IllegalStateException("disk"));
        when(payments.isOrderingEnabled()).thenThrow(new IllegalStateException("cfg"));
        WarmUpLifecycle warmUp = lifecycle();

        assertDoesNotThrow(warmUp::start);

        assertTrue(warmUp.isRunning());
        verify(payments, times(3)).isOrderingEnabled();
        verify(hls, times(6)).findPlaylist(anyString());
    }

    @Test
    void failingFeedStillWarmsTheOtherTargets() {
        when(stream.getVideosToStream()).thenThrow(new IllegalStateException("feed"));
        WarmUpLifecycle warmUp = lifecycle();

        assertDoesNotThrow(warmUp::start);

        verify(collections, times(3)).getPublic();
        verify(payments, times(3)).isOrderingEnabled();
        verifyNoInteractions(reactions);
    }

    @Test
    void unserializableResultIsCountedNotThrown() {
        when(stream.getVideosToStream()).thenReturn(feed(1));
        JsonMapper broken = mock(JsonMapper.class);
        when(broken.writeValueAsString(org.mockito.ArgumentMatchers.any())).thenThrow(new IllegalStateException("json"));
        WarmUpLifecycle warmUp = new WarmUpLifecycle(stream, collections, reactions, hls, payments, broken, props);
        when(collections.getPublic()).thenReturn(List.of());

        assertDoesNotThrow(warmUp::start);

        verify(payments, times(3)).isOrderingEnabled();
    }

    @Test
    void timeBudgetStopsTheRounds() {
        when(stream.getVideosToStream()).thenReturn(feed(3));
        props.getWarmup().setRounds(1_000_000);
        props.getWarmup().setMaxDuration(Duration.ofMillis(30));
        WarmUpLifecycle warmUp = lifecycle();

        long begin = System.nanoTime();
        warmUp.start();
        long elapsedMs = Duration.ofNanos(System.nanoTime() - begin).toMillis();

        assertTrue(elapsedMs < 5_000, "budget must bound the run, took " + elapsedMs + " ms");
        verify(stream, org.mockito.Mockito.atLeastOnce()).getVideosToStream();
    }

    @Test
    void zeroBudgetOnlyRunsTheFirstFeedRead() {
        when(stream.getVideosToStream()).thenReturn(feed(3));
        props.getWarmup().setMaxDuration(Duration.ZERO);
        WarmUpLifecycle warmUp = lifecycle();

        warmUp.start();

        verify(stream, times(1)).getVideosToStream();
        verify(collections, times(1)).getPublic();
    }

    @Test
    void disabledMakesNoCalls() {
        props.getWarmup().setEnabled(false);
        WarmUpLifecycle warmUp = lifecycle();

        warmUp.start();

        assertTrue(warmUp.isRunning());
        verifyNoInteractions(stream, collections, reactions, hls, payments);
    }

    @Test
    void stopClearsRunningAndAutoStartupIsOn() {
        WarmUpLifecycle warmUp = lifecycle();
        assertFalse(warmUp.isRunning());
        assertTrue(warmUp.isAutoStartup());

        warmUp.start();
        warmUp.stop();

        assertFalse(warmUp.isRunning());
    }

    @Test
    void phaseIsBelowTheBootWebServerLifecycle() throws Exception {
        Class<?> type = Class.forName("org.springframework.boot.web.server.servlet.context.WebServerStartStopLifecycle");
        Constructor<?> ctor = type.getDeclaredConstructor(ServletWebServerApplicationContext.class, WebServer.class);
        ctor.setAccessible(true);
        SmartLifecycle web = (SmartLifecycle) ctor.newInstance(mock(ServletWebServerApplicationContext.class), mock(WebServer.class));

        assertEquals(web.getPhase(), WarmUpLifecycle.WEB_SERVER_START_STOP_PHASE, "copied constant drifted from Boot");
        assertTrue(lifecycle().getPhase() < web.getPhase());
    }
}
