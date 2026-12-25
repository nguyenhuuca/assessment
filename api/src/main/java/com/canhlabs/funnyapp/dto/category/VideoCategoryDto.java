package com.canhlabs.funnyapp.dto.category;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A video category (ADR-0048). {@code videoCount} is filled for the admin list only. */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VideoCategoryDto {
    private Long id;
    private String slug;
    private String nameVi;
    private String nameEn;
    private String icon;
    private int sortOrder;
    private boolean active;
    private Long videoCount;
}
