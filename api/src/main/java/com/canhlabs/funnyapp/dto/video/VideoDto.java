package com.canhlabs.funnyapp.dto.video;
import com.canhlabs.funnyapp.dto.BaseDto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class VideoDto extends BaseDto {
    private Long id;
    private String userShared;
    private String title;
    private String desc;
    private String embedLink;
    private String urlLink;
    private String fileId;
    private Long viewCount;
    /** HLS playlist URL; null unless the HLS flag is on and the rendition is READY (BR-8). */
    private String hlsUrl;
    /** Slug of the video's active category; null when uncategorized or the category is hidden (ADR-0048). */
    private String category;
    /** Creator's story / background (plain text, line breaks kept); null when there is none. */
    private String story;
}
