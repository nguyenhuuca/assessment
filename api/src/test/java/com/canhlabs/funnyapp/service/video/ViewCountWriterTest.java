package com.canhlabs.funnyapp.service.video;

import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ViewCountWriterTest {

    private static final LocalDate DAY = LocalDate.of(2027, 1, 2);

    private final VideoSourceRepository repo = mock(VideoSourceRepository.class);
    private final ViewCountWriter writer = new ViewCountWriter(repo);

    @Test
    void write_addsToTheCounterAndThenToTheDay() {
        when(repo.addViewCount(7L, 3L)).thenReturn(1);

        writer.write(7L, DAY, 3L);

        var order = inOrder(repo);
        order.verify(repo).addViewCount(7L, 3L);
        order.verify(repo).addDailyViews(7L, DAY, 3L);
    }

    @Test
    void write_skipsTheDayRowWhenNoVideoWasCounted() {
        writer.write(7L, DAY, 3L);

        verify(repo, never()).addDailyViews(7L, DAY, 3L);
    }

    @Test
    void write_isOneTransactionAndLetsFailuresOut() throws Exception {
        when(repo.addViewCount(7L, 1L)).thenReturn(1);
        when(repo.addDailyViews(7L, DAY, 1L)).thenThrow(new IllegalStateException("db down"));

        assertThatThrownBy(() -> writer.write(7L, DAY, 1L)).isInstanceOf(IllegalStateException.class);
        assertThat(ViewCountWriter.class.getMethod("write", Long.class, LocalDate.class, long.class)
                .getAnnotation(Transactional.class)).isNotNull();
    }
}
