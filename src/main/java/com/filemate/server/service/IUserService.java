package com.filemate.server.service;

import com.filemate.server.domain.dto.PrincipalInfoDTO;

/**
 * 用户服务接口。
 */
public interface IUserService {

    /** 获取当前登录主体信息 */
    PrincipalInfoDTO getPrincipal(String principalType, Long id);
}
