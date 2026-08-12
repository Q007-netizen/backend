package com.filemate.server.domain.dto;

import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class RenameIntentDTO extends OperationIntentDTO {
    private String newName;
}
