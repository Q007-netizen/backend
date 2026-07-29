package com.filemate.server.controller;

import com.filemate.server.domain.dto.PrincipalInfoDTO;
import com.filemate.server.domain.vo.ApiEnvelope;
import com.filemate.server.domain.vo.PrincipalVO;
import com.filemate.server.service.IUserService;
import com.filemate.server.utils.RequestContext;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController {

    private final IUserService userService;

    /**
     * 获取当前用户信息。
     */
    @GetMapping("/me")
    public ApiEnvelope<PrincipalVO> getCurrentPrincipal(Authentication auth) {
        if (auth == null || auth.getDetails() == null) {
            return ApiEnvelope.success(
                    PrincipalVO.builder().principalType("GUEST").displayName("访客").usesServerAiKey(false).build(),
                    RequestContext.getRequestId()
            );
        }
        String principalType = (String) auth.getDetails();
        Long id = Long.parseLong(auth.getName());

        PrincipalInfoDTO info = userService.getPrincipal(principalType, id);
        if (info == null) {
            return ApiEnvelope.success(
                    PrincipalVO.builder().principalType("GUEST").displayName("访客").usesServerAiKey(false).build(),
                    RequestContext.getRequestId()
            );
        }

        return ApiEnvelope.success(
                PrincipalVO.builder()
                        .principalType(info.getPrincipalType())
                        .displayName(info.getDisplayName())
                        .usesServerAiKey(info.isServerAiKey())
                        .build(),
                RequestContext.getRequestId()
        );
    }
}
