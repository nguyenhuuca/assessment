package com.canhlabs.funnyapp.service.impl;

import com.canhlabs.funnyapp.cache.FeedCache;
import com.canhlabs.funnyapp.dto.category.VideoCategoryDto;
import com.canhlabs.funnyapp.dto.category.VideoCategoryRequest;
import com.canhlabs.funnyapp.entity.VideoCategory;
import com.canhlabs.funnyapp.exception.CustomException;
import com.canhlabs.funnyapp.exception.ResourceNotFoundException;
import com.canhlabs.funnyapp.repo.VideoCategoryRepository;
import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import com.canhlabs.funnyapp.service.VideoCategoryService;
import com.canhlabs.funnyapp.utils.Contract;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Admin-managed video categories (ADR-0048). Every write invalidates the feed cache, because
 * {@code VideoDto.category} is the slug of an active category.
 */
@Service
public class VideoCategoryServiceImpl implements VideoCategoryService {

    static final Pattern SLUG = Pattern.compile("^[a-z0-9-]{1,40}$");
    static final Pattern ICON = Pattern.compile("^[a-z0-9_]{1,40}$");
    static final int MAX_NAME = 60;
    static final int MAX_SORT = 9999;

    private VideoCategoryRepository categoryRepository;
    private VideoSourceRepository videoSourceRepository;
    private FeedCache feedCache;

    @Autowired
    public void injectCategoryRepository(VideoCategoryRepository categoryRepository) {
        this.categoryRepository = categoryRepository;
    }

    @Autowired
    public void injectVideoSourceRepository(VideoSourceRepository videoSourceRepository) {
        this.videoSourceRepository = videoSourceRepository;
    }

    @Autowired
    public void injectFeedCache(FeedCache feedCache) {
        this.feedCache = feedCache;
    }

    @Override
    public List<VideoCategoryDto> listAll() {
        Map<Long, Long> counts = new HashMap<>();
        for (Object[] row : videoSourceRepository.countGroupedByCategory()) {
            counts.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
        }
        return categoryRepository.findAllByOrderBySortOrderAscIdAsc().stream()
                .map(c -> toDto(c, counts.getOrDefault(c.getId(), 0L)))
                .toList();
    }

    @Override
    public List<VideoCategoryDto> listActive() {
        return categoryRepository.findAllByActiveTrueOrderBySortOrderAscIdAsc().stream()
                .map(c -> toDto(c, null))
                .toList();
    }

    @Override
    public Map<Long, String> activeSlugs() {
        return categoryRepository.findAllByActiveTrueOrderBySortOrderAscIdAsc().stream()
                .collect(Collectors.toMap(VideoCategory::getId, VideoCategory::getSlug));
    }

    @Override
    @Transactional
    public VideoCategoryDto create(VideoCategoryRequest request) {
        Contract.require(request != null, "Category is required");
        String slug = request.getSlug() == null ? "" : request.getSlug().trim();
        Contract.require(SLUG.matcher(slug).matches(),
                "Slug must be 1-40 characters: lowercase letters, digits or '-'");
        if (categoryRepository.existsBySlug(slug)) {
            throw CustomException.builder()
                    .status(HttpStatus.CONFLICT)
                    .message("Category slug already exists: " + slug)
                    .build();
        }
        VideoCategory category = new VideoCategory();
        category.setSlug(slug);
        apply(category, request);
        VideoCategory saved = categoryRepository.save(category);
        feedCache.invalidate();
        return toDto(saved, 0L);
    }

    @Override
    @Transactional
    public VideoCategoryDto update(Long id, VideoCategoryRequest request) {
        Contract.require(request != null, "Category is required");
        VideoCategory category = find(id);
        apply(category, request);
        VideoCategory saved = categoryRepository.save(category);
        feedCache.invalidate();
        return toDto(saved, videoSourceRepository.countByCategoryId(id));
    }

    @Override
    @Transactional
    public long delete(Long id) {
        VideoCategory category = find(id);
        long affected = videoSourceRepository.countByCategoryId(id);
        // video_sources.category_id is ON DELETE SET NULL: its videos become uncategorized.
        categoryRepository.delete(category);
        feedCache.invalidate();
        return affected;
    }

    @Override
    public boolean exists(Long id) {
        return id != null && categoryRepository.existsById(id);
    }

    private VideoCategory find(Long id) {
        return categoryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found: " + id));
    }

    private static void apply(VideoCategory category, VideoCategoryRequest request) {
        category.setNameVi(name(request.getNameVi(), "Vietnamese name"));
        category.setNameEn(name(request.getNameEn(), "English name"));
        String icon = request.getIcon() == null ? "" : request.getIcon().trim();
        Contract.require(ICON.matcher(icon).matches(),
                "Icon must be a Material Symbols name: 1-40 lowercase letters, digits or '_'");
        category.setIcon(icon);
        int sortOrder = request.getSortOrder() == null ? 0 : request.getSortOrder();
        Contract.require(sortOrder >= 0 && sortOrder <= MAX_SORT, "Sort order must be between 0 and " + MAX_SORT);
        category.setSortOrder(sortOrder);
        if (request.getActive() != null) {
            category.setActive(request.getActive());
        }
    }

    private static String name(String value, String label) {
        String trimmed = value == null ? "" : value.trim();
        Contract.require(!trimmed.isEmpty() && trimmed.length() <= MAX_NAME,
                label + " is required and must be at most " + MAX_NAME + " characters");
        return trimmed;
    }

    private static VideoCategoryDto toDto(VideoCategory c, Long videoCount) {
        return VideoCategoryDto.builder()
                .id(c.getId())
                .slug(c.getSlug())
                .nameVi(c.getNameVi())
                .nameEn(c.getNameEn())
                .icon(c.getIcon())
                .sortOrder(c.getSortOrder())
                .active(c.isActive())
                .videoCount(videoCount)
                .build();
    }
}
