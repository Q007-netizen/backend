package com.filemate.server.service;

import com.filemate.server.enums.AuthAuditEvent;

/**
 * 鉴权审计服务。调用方不得传入密码、Token 或未脱敏的请求正文。
 */
public interface IAuthAuditService {

    void record(Long userId, String username, AuthAuditEvent event, String failureCode);
}
