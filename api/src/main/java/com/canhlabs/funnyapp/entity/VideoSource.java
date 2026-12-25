package com.canhlabs.funnyapp.entity;

import com.canhlabs.funnyapp.enums.HlsStatus;
import com.canhlabs.funnyapp.enums.VideoStatus;
import com.canhlabs.funnyapp.enums.VideoVisibility;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

@Entity
@Table(name = "video_sources")
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
@Data
public class VideoSource extends BaseDomain {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "video_id", nullable = false)
    private Long videoId;

    @Column(name = "source_type", nullable = false, length = 50)
    private String sourceType;

    @Column(name = "source_id", nullable = false, length = 255)
    private String sourceId;

    @Column(name = "source_url", columnDefinition = "TEXT")
    private String sourceUrl;

    @Column(name = "credentials_ref", length = 255)
    private String credentialsRef;

    @Column(name = "title")
    private String title;

    @Column(name = "description")
    private String desc;


    @Enumerated(EnumType.STRING)
    @Column(name = "visibility", nullable = false, length = 20)
    @Builder.Default
    private VideoVisibility visibility = VideoVisibility.FEED;

    @Column(name = "thumbnail_path")
    private String thumbnailPath;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private VideoStatus status = VideoStatus.PUBLISHED;

    @Column(name = "priority", nullable = false)
    @Builder.Default
    private Integer priority = 0;

    /** Only changed by VideoSourceRepository.addViewCount (batched by ViewCountBuffer): a save() must never overwrite concurrent increments. */
    @Column(name = "view_count", nullable = false, insertable = false, updatable = false)
    private long viewCount;

    /** Size in bytes of the cached full file; null until known. */
    @Column(name = "file_size")
    private Long fileSize;

    /** HLS rendition state (ADR-0031). Drive videos only; every other row stays NONE. */
    @Enumerated(EnumType.STRING)
    @Column(name = "hls_status", nullable = false, length = 20)
    @Builder.Default
    private HlsStatus hlsStatus = HlsStatus.NONE;

    /** {@code HlsErrorCode} name; null unless {@link #hlsStatus} is ERROR. */
    @Column(name = "hls_error", length = 40)
    private String hlsError;

    /** Creator's story / background, plain text (max 5000); null = none. */
    @Column(name = "story", columnDefinition = "TEXT")
    private String story;

    /** {@code video_categories.id}; null = uncategorized (ADR-0048). */
    @Column(name = "category_id")
    private Long categoryId;

}
