package com.filemate.server.domain.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/** Full-baseline batch for virtual categories and category-file relations. */
@Data
public class BaselineCategoriesDTO {
    @NotBlank
    @Pattern(regexp = "^[0-9a-fA-F-]{36}$")
    private String deviceId;

    @NotBlank
    @Pattern(regexp = "^[0-9a-fA-F-]{36}$")
    private String generationId;

    @NotBlank
    @Pattern(regexp = "^[0-9a-fA-F-]{36}$")
    private String batchId;

    @NotNull
    @Size(max = 500)
    private List<@Valid CategoryItem> categories;

    @NotNull
    @Size(max = 1000)
    private List<@Valid RelationItem> relations;

    @Data
    public static class CategoryItem {
        @NotBlank
        @Pattern(regexp = "^[0-9a-fA-F-]{36}$")
        private String categoryUid;

        @NotBlank
        @Size(max = 120)
        private String name;

        @Size(max = 32)
        private String colorToken;

        @Size(max = 32)
        private String iconToken;

        private Integer sortOrder;

        @NotNull
        @Min(1)
        private Long clientVersion;
    }

    @Data
    public static class RelationItem {
        @NotBlank
        @Pattern(regexp = "^[0-9a-fA-F-]{36}$")
        private String relationUid;

        @NotBlank
        @Pattern(regexp = "^[0-9a-fA-F-]{36}$")
        private String categoryUid;

        @NotBlank
        @Pattern(regexp = "^[0-9a-fA-F-]{36}$")
        private String fileUid;

        @NotNull
        private Boolean assigned;

        @NotNull
        @Min(1)
        private Long clientVersion;
    }
}
