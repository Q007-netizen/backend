package com.filemate.server.service;

import com.filemate.server.domain.vo.AttachmentVO;

/**
 * 附件服务接口。
 */
public interface IAttachmentService {

    /**
     * 上传并排队解析附件。
     * @return 附件 VO（含 attachmentId 和待解析状态）
     */
    AttachmentVO upload(String conversationId, String clientAttachmentId,
                         String originalName, String declaredMimeType,
                         byte[] content, Long principalId, String principalType) throws Exception;

    /**
     * 查询附件解析状态。
     */
    AttachmentVO get(String attachmentId, Long principalId, String principalType);

    /**
     * 删除附件。
     */
    void delete(String attachmentId, Long principalId, String principalType);
}
