package com.filemate.server.domain.dto;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * DELETE_FILE 模型只负责提取筛选条件，不能决定文件身份或执行参数。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class DeleteFileIntentDTO extends OperationIntentDTO {
}
