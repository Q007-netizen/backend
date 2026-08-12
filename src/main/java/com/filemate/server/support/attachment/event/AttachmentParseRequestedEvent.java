package com.filemate.server.support.attachment.event;

/**
 * 附件记录提交后触发的解析请求，只传数据库 ID，避免在线程队列中长期持有文件字节。
 */
public record AttachmentParseRequestedEvent(Long attachmentId) {
}
