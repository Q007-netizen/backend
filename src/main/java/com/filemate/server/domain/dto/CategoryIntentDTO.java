package com.filemate.server.domain.dto;

import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class CategoryIntentDTO extends OperationIntentDTO {
    private String categoryId;
    private String categoryName;
    private Boolean createIfMissing;
}
