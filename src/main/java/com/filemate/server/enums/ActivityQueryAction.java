package com.filemate.server.enums;

/**
 * Android 时间线中可被 Agent 查询的标准化活动类型。
 */
public enum ActivityQueryAction {
    NEW,
    MODIFIED,
    OPENED,
    FAVORITED,
    UNFAVORITED,
    PROCESSED,
    RENAMED,
    MOVED,
    TRASHED,
    RESTORED,
    PERMANENTLY_DELETED,
    ARCHIVE_PREVIEWED
}
