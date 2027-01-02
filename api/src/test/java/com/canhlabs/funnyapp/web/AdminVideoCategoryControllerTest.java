package com.canhlabs.funnyapp.web;

import com.canhlabs.funnyapp.dto.category.VideoCategoryDto;
import com.canhlabs.funnyapp.dto.category.VideoCategoryRequest;
import com.canhlabs.funnyapp.enums.ResultStatus;
import com.canhlabs.funnyapp.service.video.VideoCategoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminVideoCategoryControllerTest {

    private final VideoCategoryService service = mock(VideoCategoryService.class);
    private AdminVideoCategoryController controller;
    private VideoCategoryController publicController;

    @BeforeEach
    void setUp() {
        controller = new AdminVideoCategoryController();
        controller.injectCategoryService(service);
        publicController = new VideoCategoryController();
        publicController.injectCategoryService(service);
    }

    private static VideoCategoryDto dto(long id) {
        return VideoCategoryDto.builder().id(id).slug("funny").nameVi("Hài").nameEn("Funny").icon("movie").build();
    }

    @Test
    void list_returnsAll() {
        when(service.listAll()).thenReturn(List.of(dto(1)));

        var body = controller.list().getBody();

        assertEquals(ResultStatus.SUCCESS, body.getStatus());
        assertEquals(1, body.getData().size());
    }

    @Test
    void createUpdateDelete_delegate() {
        VideoCategoryRequest req = VideoCategoryRequest.builder().slug("funny").build();
        when(service.create(req)).thenReturn(dto(1));
        when(service.update(1L, req)).thenReturn(dto(1));
        when(service.delete(1L)).thenReturn(4L);

        assertEquals(1L, controller.create(req).getBody().getData().getId());
        assertEquals(1L, controller.update(1L, req).getBody().getData().getId());
        assertEquals(4L, controller.delete(1L).getBody().getData());
    }

    @Test
    void publicList_returnsActive() {
        when(service.listActive()).thenReturn(List.of(dto(1), dto(2)));

        assertEquals(2, publicController.listActive().getBody().getData().size());
    }
}
