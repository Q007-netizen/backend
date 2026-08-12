package com.filemate.server.support.attachment.event;

/**
 * 附件软删除事务提交后触发的物理文件清理请求。
 */
public record AttachmentFileCleanupRequestedEvent(Long attachmentId) {
}
