package com.canhlabs.funnyapp.service.video;

import com.canhlabs.funnyapp.cache.FeedCache;
import com.canhlabs.funnyapp.dto.category.VideoCategoryDto;
import com.canhlabs.funnyapp.dto.category.VideoCategoryRequest;
import com.canhlabs.funnyapp.entity.VideoCategory;
import com.canhlabs.funnyapp.exception.CustomException;
import com.canhlabs.funnyapp.repo.VideoCategoryRepository;
import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class VideoCategoryServiceImplTest {

    private final VideoCategoryRepository categoryRepository = mock(VideoCategoryRepository.class);
    private final VideoSourceRepository videoSourceRepository = mock(VideoSourceRepository.class);
    private final FeedCache feedCache = mock(FeedCache.class);
    private VideoCategoryServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new VideoCategoryServiceImpl();
        service.injectCategoryRepository(categoryRepository);
        service.injectVideoSourceRepository(videoSourceRepository);
        service.injectFeedCache(feedCache);
        when(categoryRepository.save(any(VideoCategory.class))).thenAnswer(inv -> {
            VideoCategory c = inv.getArgument(0);
            if (c.getId() == null) {
                c.setId(42L);
            }
            return c;
        });
    }

    private static VideoCategory category(long id, String slug, boolean active) {
        VideoCategory c = new VideoCategory();
        c.setId(id);
        c.setSlug(slug);
        c.setNameVi("Tên " + slug);
        c.setNameEn("Name " + slug);
        c.setIcon("movie");
        c.setSortOrder((int) id * 10);
        c.setActive(active);
        return c;
    }

    private static VideoCategoryRequest request(String slug) {
        return VideoCategoryRequest.builder()
                .slug(slug).nameVi(" Hài hước ").nameEn("Funny").icon("sentiment_very_satisfied").sortOrder(5)
                .build();
    }

    @Test
    void listAll_addsVideoCounts_zeroWhenNone() {
        when(categoryRepository.findAllByOrderBySortOrderAscIdAsc())
                .thenReturn(List.of(category(1, "funny", true), category(2, "drama", false)));
        when(videoSourceRepository.countGroupedByCategory()).thenReturn(List.<Object[]>of(new Object[]{1L, 7L}));

        List<VideoCategoryDto> all = service.listAll();

        assertEquals(2, all.size());
        assertEquals(7L, all.get(0).getVideoCount());
        assertEquals(0L, all.get(1).getVideoCount());
        assertFalse(all.get(1).isActive());
    }

    @Test
    void listActive_hasNoCounts() {
        when(categoryRepository.findAllByActiveTrueOrderBySortOrderAscIdAsc()).thenReturn(List.of(category(1, "funny", true)));

        List<VideoCategoryDto> active = service.listActive();

        assertEquals("funny", active.get(0).getSlug());
        assertNull(active.get(0).getVideoCount());
    }

    @Test
    void activeSlugs_mapsIdToSlug() {
        when(categoryRepository.findAllByActiveTrueOrderBySortOrderAscIdAsc())
                .thenReturn(List.of(category(1, "funny", true), category(3, "music", true)));

        assertEquals(Map.of(1L, "funny", 3L, "music"), service.activeSlugs());
    }

    @Test
    void create_trimsAndSaves_invalidatesFeed() {
        VideoCategoryDto dto = service.create(request(" music "));

        ArgumentCaptor<VideoCategory> saved = ArgumentCaptor.forClass(VideoCategory.class);
        verify(categoryRepository).save(saved.capture());
        assertEquals("music", saved.getValue().getSlug());
        assertEquals("Hài hước", saved.getValue().getNameVi());
        assertTrue(saved.getValue().isActive());
        assertEquals(42L, dto.getId());
        assertEquals(0L, dto.getVideoCount());
        verify(feedCache).invalidate();
    }

    @Test
    void create_duplicateSlug_conflict() {
        when(categoryRepository.existsBySlug("funny")).thenReturn(true);

        CustomException ex = assertThrows(CustomException.class, () -> service.create(request("funny")));

        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        verify(categoryRepository, never()).save(any());
    }

    @Test
    void create_rejectsBadInput() {
        assertThrows(CustomException.class, () -> service.create(null));
        assertThrows(CustomException.class, () -> service.create(request("Bad Slug")));
        assertThrows(CustomException.class, () -> service.create(request("")));

        VideoCategoryRequest noName = request("ok");
        noName.setNameEn("  ");
        assertThrows(CustomException.class, () -> service.create(noName));

        VideoCategoryRequest longName = request("ok");
        longName.setNameVi("x".repeat(61));
        assertThrows(CustomException.class, () -> service.create(longName));

        VideoCategoryRequest badIcon = request("ok");
        badIcon.setIcon("<svg>");
        assertThrows(CustomException.class, () -> service.create(badIcon));

        VideoCategoryRequest badOrder = request("ok");
        badOrder.setSortOrder(-1);
        assertThrows(CustomException.class, () -> service.create(badOrder));

        verify(categoryRepository, never()).save(any());
    }

    @Test
    void create_defaultsSortOrderToZero() {
        VideoCategoryRequest req = request("other");
        req.setSortOrder(null);

        assertEquals(0, service.create(req).getSortOrder());
    }

    @Test
    void update_keepsSlug_changesFields() {
        VideoCategory existing = category(1, "funny", true);
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(existing));
        when(videoSourceRepository.countByCategoryId(1L)).thenReturn(4L);
        VideoCategoryRequest req = request("renamed");
        req.setActive(false);

        VideoCategoryDto dto = service.update(1L, req);

        assertEquals("funny", dto.getSlug());
        assertEquals("Funny", dto.getNameEn());
        assertFalse(dto.isActive());
        assertEquals(4L, dto.getVideoCount());
        verify(feedCache).invalidate();
    }

    @Test
    void update_nullActive_keepsFlag() {
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(category(1, "funny", false)));

        assertFalse(service.update(1L, request("x")).isActive());
    }

    @Test
    void update_missing_throws() {
        when(categoryRepository.findById(9L)).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> service.update(9L, request("x")));
        assertThrows(CustomException.class, () -> service.update(9L, null));
    }

    @Test
    void delete_returnsAffectedCount() {
        VideoCategory existing = category(2, "drama", true);
        when(categoryRepository.findById(2L)).thenReturn(Optional.of(existing));
        when(videoSourceRepository.countByCategoryId(2L)).thenReturn(3L);

        assertEquals(3L, service.delete(2L));

        verify(categoryRepository).delete(existing);
        verify(feedCache).invalidate();
    }

    @Test
    void exists_handlesNull() {
        when(categoryRepository.existsById(1L)).thenReturn(true);

        assertTrue(service.exists(1L));
        assertFalse(service.exists(null));
    }
}
