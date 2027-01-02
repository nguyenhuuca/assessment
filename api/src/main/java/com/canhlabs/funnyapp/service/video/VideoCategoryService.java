package com.canhlabs.funnyapp.service.video;

import com.canhlabs.funnyapp.dto.category.VideoCategoryDto;
import com.canhlabs.funnyapp.dto.category.VideoCategoryRequest;

import java.util.List;
import java.util.Map;

/** Admin-managed video categories (ADR-0048). */
public interface VideoCategoryService {
    /** Every category with its video count, by sort order. */
    List<VideoCategoryDto> listAll();

    /** Active categories by sort order, without counts (public). */
    List<VideoCategoryDto> listActive();

    /** Category id → slug of every active category; used to fill {@code VideoDto.category}. */
    Map<Long, String> activeSlugs();

    /** @throws com.canhlabs.funnyapp.exception.CustomException 409 when the slug is taken */
    VideoCategoryDto create(VideoCategoryRequest request);

    /** Names, icon, order and active flag; the slug never changes. */
    VideoCategoryDto update(Long id, VideoCategoryRequest request);

    /** @return how many videos became uncategorized */
    long delete(Long id);

    /** @return true when a category with this id exists */
    boolean exists(Long id);
}
