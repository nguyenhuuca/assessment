package com.canhlabs.funnyapp.web;

import com.canhlabs.funnyapp.aop.AuditLog;
import com.canhlabs.funnyapp.aop.HasPermission;
import com.canhlabs.funnyapp.dto.category.VideoCategoryDto;
import com.canhlabs.funnyapp.dto.category.VideoCategoryRequest;
import com.canhlabs.funnyapp.dto.webapi.ResultListInfo;
import com.canhlabs.funnyapp.dto.webapi.ResultObjectInfo;
import com.canhlabs.funnyapp.enums.Permission;
import com.canhlabs.funnyapp.enums.ResultStatus;
import com.canhlabs.funnyapp.service.video.VideoCategoryService;
import com.canhlabs.funnyapp.utils.AppConstant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Admin CRUD for video categories (ADR-0048). */
@RestController
@RequestMapping(AppConstant.API.BASE_URL + "/admin/video-categories")
@PreAuthorize("hasRole('ADMIN')")
public class AdminVideoCategoryController {

    private VideoCategoryService categoryService;

    @Autowired
    public void injectCategoryService(VideoCategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @GetMapping
    public ResponseEntity<ResultListInfo<VideoCategoryDto>> list() {
        return ResponseEntity.ok(ResultListInfo.<VideoCategoryDto>builder()
                .status(ResultStatus.SUCCESS)
                .data(categoryService.listAll())
                .build());
    }

    @PostMapping
    @AuditLog("createVideoCategory")
    @HasPermission(perm = Permission.ADMIN)
    public ResponseEntity<ResultObjectInfo<VideoCategoryDto>> create(
            @RequestBody(required = false) VideoCategoryRequest request) {
        return ResponseEntity.ok(ResultObjectInfo.<VideoCategoryDto>builder()
                .status(ResultStatus.SUCCESS)
                .data(categoryService.create(request))
                .build());
    }

    @PutMapping("/{id}")
    @AuditLog("updateVideoCategory")
    @HasPermission(perm = Permission.ADMIN)
    public ResponseEntity<ResultObjectInfo<VideoCategoryDto>> update(
            @PathVariable Long id,
            @RequestBody(required = false) VideoCategoryRequest request) {
        return ResponseEntity.ok(ResultObjectInfo.<VideoCategoryDto>builder()
                .status(ResultStatus.SUCCESS)
                .data(categoryService.update(id, request))
                .build());
    }

    /** The response data is how many videos became uncategorized. */
    @DeleteMapping("/{id}")
    @AuditLog("deleteVideoCategory")
    @HasPermission(perm = Permission.ADMIN)
    public ResponseEntity<ResultObjectInfo<Long>> delete(@PathVariable Long id) {
        return ResponseEntity.ok(ResultObjectInfo.<Long>builder()
                .status(ResultStatus.SUCCESS)
                .data(categoryService.delete(id))
                .build());
    }
}
