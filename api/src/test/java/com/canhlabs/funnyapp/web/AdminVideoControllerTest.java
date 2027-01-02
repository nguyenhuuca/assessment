package com.canhlabs.funnyapp.web;

import com.canhlabs.funnyapp.dto.admin.AdminHlsStatusDto;
import com.canhlabs.funnyapp.enums.HlsStatus;
import com.canhlabs.funnyapp.dto.admin.AdminStatsDto;
import com.canhlabs.funnyapp.dto.admin.AdminVideoDto;
import com.canhlabs.funnyapp.dto.webapi.ResultObjectInfo;
import com.canhlabs.funnyapp.enums.ResultStatus;
import com.canhlabs.funnyapp.enums.VideoStatus;
import com.canhlabs.funnyapp.enums.VideoVisibility;
import com.canhlabs.funnyapp.service.admin.AdminVideoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class AdminVideoControllerTest {

    @Mock AdminVideoService adminVideoService;

    @InjectMocks AdminVideoController controller;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        controller.injectAdminVideoService(adminVideoService);
    }

    // ── GET /videos ────────────────────────────────────────────────────────────

    @Test
    void getVideos_noStatusFilter_returnsOkWithPage() {
        Page<AdminVideoDto> page = new PageImpl<>(List.of(adminVideoDto(1L, VideoStatus.PUBLISHED)));
        when(adminVideoService.getVideos(eq(null), eq(null), eq(null), any())).thenReturn(page);

        ResponseEntity<ResultObjectInfo<Page<AdminVideoDto>>> response =
                controller.getVideos(PageRequest.of(0, 20), null, null, null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(ResultStatus.SUCCESS, response.getBody().getStatus());
        assertEquals(1, response.getBody().getData().getContent().size());
    }

    @Test
    void getVideos_withQ_passesQToService() {
        when(adminVideoService.getVideos(eq(VideoStatus.FLAGGED), eq("cat"), eq(null), any())).thenReturn(Page.empty());

        controller.getVideos(PageRequest.of(0, 20), VideoStatus.FLAGGED, "cat", null);

        verify(adminVideoService).getVideos(eq(VideoStatus.FLAGGED), eq("cat"), eq(null), any());
    }

    @Test
    void getVideos_withStatusFilter_passesStatusToService() {
        when(adminVideoService.getVideos(eq(VideoStatus.FLAGGED), eq(null), eq(null), any())).thenReturn(Page.empty());

        controller.getVideos(PageRequest.of(0, 20), VideoStatus.FLAGGED, null, null);

        verify(adminVideoService).getVideos(eq(VideoStatus.FLAGGED), eq(null), eq(null), any());
    }

    // ── PATCH /videos/{id}/status ─────────────────────────────────────────────

    @Test
    void updateVideoStatus_validStatus_returnsOk() {
        when(adminVideoService.updateStatus(1L, VideoStatus.FLAGGED)).thenReturn(true);

        ResponseEntity<ResultObjectInfo<String>> response =
                controller.updateVideoStatus(1L, Map.of("status", "FLAGGED"));

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(ResultStatus.SUCCESS, response.getBody().getStatus());
        verify(adminVideoService).updateStatus(1L, VideoStatus.FLAGGED);
    }

    @Test
    void updateVideoStatus_invalidStatus_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException.class,
                () -> controller.updateVideoStatus(1L, Map.of("status", "INVALID_STATUS")));
    }

    // ── PUT / DELETE /videos/{id}/hls ─────────────────────────────────────────

    @Test
    void enableVideoHls_returnsStatusFromService() {
        AdminHlsStatusDto dto = AdminHlsStatusDto.builder().id(42L).hlsStatus(HlsStatus.PENDING).build();
        when(adminVideoService.enableHls(42L)).thenReturn(dto);

        ResponseEntity<ResultObjectInfo<AdminHlsStatusDto>> response = controller.enableVideoHls(42L);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(ResultStatus.SUCCESS, response.getBody().getStatus());
        assertSame(dto, response.getBody().getData());
    }

    @Test
    void disableVideoHls_returnsStatusFromService() {
        AdminHlsStatusDto dto = AdminHlsStatusDto.builder().id(42L).hlsStatus(HlsStatus.NONE).build();
        when(adminVideoService.disableHls(42L)).thenReturn(dto);

        ResponseEntity<ResultObjectInfo<AdminHlsStatusDto>> response = controller.disableVideoHls(42L);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertSame(dto, response.getBody().getData());
    }

    // ── PATCH /videos/{id}/priority ───────────────────────────────────────────

    @Test
    void updateVideoPriority_validValue_returnsOk() {
        doNothing().when(adminVideoService).updatePriority(1L, 50);

        ResponseEntity<ResultObjectInfo<String>> response =
                controller.updateVideoPriority(1L, Map.of("priority", 50));

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(ResultStatus.SUCCESS, response.getBody().getStatus());
        verify(adminVideoService).updatePriority(1L, 50);
    }

    // ── PATCH /videos/{id}/details ────────────────────────────────────────────

    @Test
    void updateVideoDetails_valid_delegatesAndReturnsOk() {
        ResponseEntity<ResultObjectInfo<String>> response =
                controller.updateVideoDetails(1L, Map.of("title", "T", "description", "D"));

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("Details updated", response.getBody().getMessage());
        verify(adminVideoService).updateDetails(1L, "T", "D", null);
    }

    @Test
    void updateVideoDetails_missingDescription_passesNull() {
        controller.updateVideoDetails(1L, Map.of("title", "T"));

        verify(adminVideoService).updateDetails(1L, "T", null, null);
    }

    @Test
    void updateVideoDetails_nullBodyOrBadTypes_rejectedWithoutService() {
        assertThrows(RuntimeException.class, () -> controller.updateVideoDetails(1L, null));
        assertThrows(RuntimeException.class, () -> controller.updateVideoDetails(1L, Map.of()));
        assertThrows(RuntimeException.class, () -> controller.updateVideoDetails(1L, Map.of("title", 5)));
        assertThrows(RuntimeException.class,
                () -> controller.updateVideoDetails(1L, Map.of("title", "T", "description", 7)));
        assertThrows(RuntimeException.class,
                () -> controller.updateVideoDetails(1L, Map.of("title", "T", "story", 7)));
        verify(adminVideoService, never()).updateDetails(any(), any(), any(), any());
    }

    @Test
    void updateVideoDetails_story_sentKeptOrCleared() {
        controller.updateVideoDetails(1L, Map.of("title", "T", "story", "Once upon a time"));
        Map<String, Object> cleared = new java.util.HashMap<>();
        cleared.put("title", "T");
        cleared.put("story", null);
        controller.updateVideoDetails(2L, cleared);

        verify(adminVideoService).updateDetails(1L, "T", null, "Once upon a time");
        verify(adminVideoService).updateDetails(2L, "T", null, "");
    }

    // ── PATCH /videos/{id}/visibility ─────────────────────────────────────────

    @Test
    void updateVideoVisibility_eachValue_callsService() {
        for (VideoVisibility v : VideoVisibility.values()) {
            ResponseEntity<ResultObjectInfo<String>> response =
                    controller.updateVideoVisibility(1L, Map.of("visibility", v.name()));

            assertEquals(HttpStatus.OK, response.getStatusCode());
            verify(adminVideoService).updateVisibility(1L, v);
        }
    }

    // CO-F1: the legacy {hidden} body is no longer accepted
    @Test
    void updateVideoVisibility_legacyHiddenBody_isRejected() {
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> controller.updateVideoVisibility(1L, Map.of("hidden", true)));

        assertEquals("visibility is required", e.getMessage());
        verifyNoInteractions(adminVideoService);
    }

    @Test
    void updateVideoVisibility_nullOrEmptyBody_isRejected() {
        RuntimeException nullBody = assertThrows(RuntimeException.class, () -> controller.updateVideoVisibility(1L, null));
        RuntimeException empty = assertThrows(RuntimeException.class, () -> controller.updateVideoVisibility(1L, Map.of()));

        assertEquals("visibility is required", nullBody.getMessage());
        assertEquals("visibility is required", empty.getMessage());
        verifyNoInteractions(adminVideoService);
    }

    @Test
    void updateVideoVisibility_unknownValue_isRejected() {
        RuntimeException unknown = assertThrows(RuntimeException.class,
                () -> controller.updateVideoVisibility(1L, Map.of("visibility", "feed")));
        RuntimeException notString = assertThrows(RuntimeException.class,
                () -> controller.updateVideoVisibility(1L, Map.of("visibility", true)));

        assertEquals("invalid visibility", unknown.getMessage());
        assertEquals("invalid visibility", notString.getMessage());
        verifyNoInteractions(adminVideoService);
    }

    // ── DELETE /videos/{id} ────────────────────────────────────────────────────

    @Test
    void deleteVideo_returnsOk() {
        doNothing().when(adminVideoService).deleteVideo(3L, false, false);

        ResponseEntity<ResultObjectInfo<String>> response = controller.deleteVideo(3L, false, false);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(ResultStatus.SUCCESS, response.getBody().getStatus());
        verify(adminVideoService).deleteVideo(3L, false, false);
    }

    @Test
    void deleteVideo_passesFileFlags() {
        controller.deleteVideo(3L, true, true);

        verify(adminVideoService).deleteVideo(3L, true, true);
    }

    // ── GET /stats ─────────────────────────────────────────────────────────────

    @Test
    void getStats_returnsOkWithStats() {
        AdminStatsDto stats = AdminStatsDto.builder()
                .totalVideos(100L).totalUsers(50L).pendingCount(5L).flaggedCount(3L).build();
        when(adminVideoService.getStats()).thenReturn(stats);

        ResponseEntity<ResultObjectInfo<AdminStatsDto>> response = controller.getStats();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(ResultStatus.SUCCESS, response.getBody().getStatus());
        assertEquals(100L, response.getBody().getData().getTotalVideos());
        assertEquals(50L,  response.getBody().getData().getTotalUsers());
        assertEquals(5L,   response.getBody().getData().getPendingCount());
        assertEquals(3L,   response.getBody().getData().getFlaggedCount());
    }

    // ── helpers ────────────────────────────────────────────────────────────────

    private static AdminVideoDto adminVideoDto(Long id, VideoStatus status) {
        AdminVideoDto dto = new AdminVideoDto();
        dto.setId(id);
        dto.setStatus(status);
        return dto;
    }

    // ── PATCH /videos/{id}/category (ADR-0048) ─────────────────────────────────

    @Test
    void updateVideoCategory_setsAndClears() {
        controller.updateVideoCategory(5L, java.util.Map.of("categoryId", 3));
        java.util.Map<String, Object> clear = new java.util.HashMap<>();
        clear.put("categoryId", null);
        controller.updateVideoCategory(6L, clear);

        verify(adminVideoService).updateCategory(5L, 3L);
        verify(adminVideoService).updateCategory(6L, null);
    }

    @Test
    void updateVideoCategory_rejectsMissingOrBadValue() {
        org.junit.jupiter.api.Assertions.assertThrows(com.canhlabs.funnyapp.exception.CustomException.class,
                () -> controller.updateVideoCategory(5L, null));
        org.junit.jupiter.api.Assertions.assertThrows(com.canhlabs.funnyapp.exception.CustomException.class,
                () -> controller.updateVideoCategory(5L, java.util.Map.of()));
        org.junit.jupiter.api.Assertions.assertThrows(com.canhlabs.funnyapp.exception.CustomException.class,
                () -> controller.updateVideoCategory(5L, java.util.Map.of("categoryId", "3")));
        org.junit.jupiter.api.Assertions.assertThrows(com.canhlabs.funnyapp.exception.CustomException.class,
                () -> controller.updateVideoCategory(5L, java.util.Map.of("categoryId", 1.5)));
    }
}
