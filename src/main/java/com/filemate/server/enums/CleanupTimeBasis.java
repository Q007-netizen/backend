package com.filemate.server.enums;

/** 时间筛选使用的可信文件索引时间字段。 */
public enum CleanupTimeBasis {
    /** 文件最后修改时间。 */
    MODIFIED_AT,
    /** 文件首次被索引发现的时间。 */
    DISCOVERED_AT
}
