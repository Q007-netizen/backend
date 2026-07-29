package com.filemate.server.enums;

/**
 * 鉴权审计事件。枚举值与 fm_auth_audit.event_type 约束保持一致。
 */
public enum AuthAuditEvent {
    LOGIN_SUCCESS,
    LOGIN_FAILED,
    LOGOUT,
    REFRESH,
    REFRESH_REPLAY
}
