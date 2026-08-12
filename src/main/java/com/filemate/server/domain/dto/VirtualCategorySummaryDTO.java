package com.filemate.server.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Android 本地虚拟分类的最小校验快照。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VirtualCategorySummaryDTO {
    @NotBlank
    @Size(max = 64)
    private String categoryId;

    @NotBlank
    @Size(max = 20)
    private String categoryName;

    @PositiveOrZero
    private int fileCount;
}
