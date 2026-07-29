package com.filemate.server.enums;

/**
 * 活动来源只用于本地筛选，不代表后端可以访问手机目录。
 */
public enum ActivityQuerySource {
    QQ,
    DOWNLOADS,
    DOCUMENTS,
    AGENT,
    MANUAL,
    SCAN,
    FILEMATE
}
