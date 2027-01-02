package com.canhlabs.funnyapp.service.video;

import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * The transactional unit of a view flush: the all-time counter and the per-day row change together or not at all, so
 * {@link ViewCountBuffer} can retry a failed write without counting anything twice.
 */
@Component
public class ViewCountWriter {

    private final VideoSourceRepository repository;

    public ViewCountWriter(VideoSourceRepository repository) {
        this.repository = repository;
    }

    /** A hidden or deleted video updates no row, so it gets no per-day row either. */
    @Transactional
    public void write(Long videoId, LocalDate day, long views) {
        if (repository.addViewCount(videoId, views) > 0) {
            repository.addDailyViews(videoId, day, views);
        }
    }
}
