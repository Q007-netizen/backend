package com.filemate.server.domain.dto;

import lombok.Data;

import java.util.List;

/** CLEANUP 第二阶段的文件元数据分析结果；文件身份只能通过 1-based 序号引用。 */
@Data
public class CleanupAnalysisDTO {

    private String summary;
    private List<Integer> possibleCleanupIndexes;
}
