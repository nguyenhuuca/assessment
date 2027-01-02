package com.canhlabs.funnyapp.web;

import com.canhlabs.funnyapp.dto.category.VideoCategoryDto;
import com.canhlabs.funnyapp.dto.webapi.ResultListInfo;
import com.canhlabs.funnyapp.enums.ResultStatus;
import com.canhlabs.funnyapp.service.video.VideoCategoryService;
import com.canhlabs.funnyapp.utils.AppConstant;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public list of active video categories for the Explore cards (ADR-0048). */
@RestController
@RequestMapping(AppConstant.API.BASE_URL + "/video-stream")
public class VideoCategoryController {

    private VideoCategoryService categoryService;

    @Autowired
    public void injectCategoryService(VideoCategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @Operation(summary = "Active video categories", description = "Active categories ordered by sort order.")
    @GetMapping("/categories")
    public ResponseEntity<ResultListInfo<VideoCategoryDto>> listActive() {
        return ResponseEntity.ok(ResultListInfo.<VideoCategoryDto>builder()
                .status(ResultStatus.SUCCESS)
                .data(categoryService.listActive())
                .build());
    }
}
