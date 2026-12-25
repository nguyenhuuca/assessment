package com.canhlabs.funnyapp.dto.category;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Create or update body. {@code slug} is read on create only; on update it is ignored (immutable). */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VideoCategoryRequest {
    private String slug;
    private String nameVi;
    private String nameEn;
    private String icon;
    private Integer sortOrder;
    private Boolean active;
}
