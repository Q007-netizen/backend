package com.filemate.server.support.agent;

/** 服务端确定性清理规则的原因编码。 */
public enum CleanupReasonCode {
    TEMPORARY_FILE,
    EMPTY_FILE,
    DUPLICATE_CONTENT,
    DUPLICATE_NAME,
    LARGE_INSTALLER,
    LARGE_ARCHIVE,
    SUSPICIOUS_NAME,
    CACHE_LOCATION,
    TINY_SUSPICIOUS_FILE,
    BROWSER_CACHE,
    MODEL_ANALYSIS
}
