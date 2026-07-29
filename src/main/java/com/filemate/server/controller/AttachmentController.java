package com.filemate.server.controller;

import com.filemate.server.domain.vo.ApiEnvelope;
import com.filemate.server.domain.vo.AttachmentVO;
import com.filemate.server.service.IAttachmentService;
import com.filemate.server.utils.RequestContext;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

@RestController
@RequestMapping("/api/v1")
public class AttachmentController {

    private final IAttachmentService attachmentService;

    public AttachmentController(IAttachmentService attachmentService) {
        this.attachmentService = attachmentService;
    }

    /**
     * 上传附件。
     */
    @PostMapping("/conversations/{conversationId}/attachments")
    public ApiEnvelope<AttachmentVO> upload(
            @PathVariable String conversationId,
            @RequestParam("file") MultipartFile file,
            @RequestParam("clientAttachmentId") String clientAttachmentId,
            Authentication auth) throws Exception {
        AttachmentVO result = attachmentService.upload(
                conversationId, clientAttachmentId,
                file.getOriginalFilename(), file.getContentType(),
                file.getBytes(),
                getPrincipalId(auth), getPrincipalType(auth)
        );
        return ApiEnvelope.success(result, RequestContext.getRequestId());
    }

    /**
     * 查询附件解析状态。
     */
    @GetMapping("/attachments/{attachmentId}")
    public ApiEnvelope<AttachmentVO> get(@PathVariable String attachmentId,
                                          Authentication auth) {
        AttachmentVO result = attachmentService.get(attachmentId,
                getPrincipalId(auth), getPrincipalType(auth));
        return ApiEnvelope.success(result, RequestContext.getRequestId());
    }

    /**
     * 删除附件。
     */
    @DeleteMapping("/attachments/{attachmentId}")
    public ApiEnvelope<Void> delete(@PathVariable String attachmentId,
                                     Authentication auth) {
        attachmentService.delete(attachmentId,
                getPrincipalId(auth), getPrincipalType(auth));
        return ApiEnvelope.success(RequestContext.getRequestId());
    }

    // ===== 内部方法 =====

    private Long getPrincipalId(Authentication auth) {
        return Long.parseLong(auth.getName());
    }

    private String getPrincipalType(Authentication auth) {
        return (String) auth.getDetails();
    }
}
