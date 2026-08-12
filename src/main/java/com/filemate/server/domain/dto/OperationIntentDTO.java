package com.filemate.server.domain.dto;

import com.filemate.server.enums.OperationScope;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 变更型文件智能体共用的安全筛选字段。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class OperationIntentDTO extends FileSearchParams {

    private OperationScope scope = OperationScope.SINGLE;

    // ════════════════════════════════════════════════════════════════════
    // 【新增 2026-08-06】上一轮文件列表的序号引用
    // 当用户引用"上一步查找到的第 N 个文件"时，模型输出 1-based 的
    // targetItemIndex；服务端据此在上一步 SEARCH_RESULT 列表中取 UID 并做
    // 可信二次解析。非空时优先于 keywords/日期/类型等全新搜索条件。
    // ════════════════════════════════════════════════════════════════════
    private Integer targetItemIndex;

    // ════════════════════════════════════════════════════════════════════
    // 【新增 2026-08-06】上一轮文件列表的整批引用
    // 用户引用"上一步查找到的这些/全部文件"时，模型输出
    // targetFromPreviousList=true（配合 scope=ALL_MATCHES、limit=null）；
    // 服务端从上一轮 SEARCH_RESULT 列表取全部 UID 做可信二次解析。
    // 与 targetItemIndex 互斥，只能二选一。
    // ════════════════════════════════════════════════════════════════════
    private Boolean targetFromPreviousList;
}
