package com.canhlabs.funnyapp.dto.admin;

import com.canhlabs.funnyapp.enums.HlsStatus;
import com.canhlabs.funnyapp.enums.VideoStatus;
import com.canhlabs.funnyapp.enums.VideoVisibility;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class AdminVideoDto {
    private Long id;
    private String title;
    private String description;
    private String thumbnailPath;
    private String creatorEmail;
    private VideoStatus status;
    private VideoVisibility visibility;
    private Long viewCount;
    /** Size in bytes of the cached full file; null when unknown. */
    private Long fileSize;
    private Integer priority;
    private Instant createdAt;
    /** Null for videos that are not on Google Drive (HLS is Drive only). */
    private HlsStatus hlsStatus;
    private String hlsError;
    /** {@code video_categories.id}; null = uncategorized (ADR-0048). */
    private Long categoryId;
    /** Creator's story / background; null when there is none. */
    private String story;
}
