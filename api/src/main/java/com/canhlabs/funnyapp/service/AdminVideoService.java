package com.canhlabs.funnyapp.service;

import com.canhlabs.funnyapp.dto.admin.AdminHlsStatusDto;
import com.canhlabs.funnyapp.dto.admin.AdminStatsDto;
import com.canhlabs.funnyapp.dto.admin.AdminVideoDto;
import com.canhlabs.funnyapp.enums.VideoStatus;
import com.canhlabs.funnyapp.enums.VideoVisibility;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface AdminVideoService {
    /** Blank {@code q} lists everything; otherwise matches title or source id (contains, case-insensitive), or the id when {@code q} is all digits. */
    Page<AdminVideoDto> getVideos(VideoStatus status, String q, Pageable pageable);
    /** @return false when the video already had that status (nothing saved). */
    boolean updateStatus(Long id, VideoStatus status);
    void updatePriority(Long id, int priority);
    /** Title is required (1..200 after trim); description is optional (max 2000, blank becomes null). Nothing is saved when both are unchanged. */
    void updateDetails(Long id, String title, String description);
    /** @return false when the video already had that visibility (nothing saved). */
    boolean updateVisibility(Long id, VideoVisibility visibility);
    /** Drive file first (a failure keeps the row), then the local file, then the row. */
    void deleteVideo(Long id, boolean deleteLocalFile, boolean deleteDriveFile);
    /** NONE or ERROR becomes PENDING and wakes the HLS worker; any other status is returned unchanged. */
    AdminHlsStatusDto enableHls(Long id);
    /** Any status becomes NONE and the rendition directory is removed when the file is not busy. */
    AdminHlsStatusDto disableHls(Long id);
    AdminStatsDto getStats();
}
