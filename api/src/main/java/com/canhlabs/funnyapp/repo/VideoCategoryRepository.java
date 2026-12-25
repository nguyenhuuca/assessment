package com.canhlabs.funnyapp.repo;

import com.canhlabs.funnyapp.entity.VideoCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface VideoCategoryRepository extends JpaRepository<VideoCategory, Long> {

    List<VideoCategory> findAllByOrderBySortOrderAscIdAsc();

    List<VideoCategory> findAllByActiveTrueOrderBySortOrderAscIdAsc();

    boolean existsBySlug(String slug);
}
