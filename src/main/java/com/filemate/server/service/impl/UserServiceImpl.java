package com.filemate.server.service.impl;

import com.filemate.server.domain.dto.PrincipalInfoDTO;
import com.filemate.server.domain.po.FmGuestIdentity;
import com.filemate.server.domain.po.FmUser;
import com.filemate.server.mapper.FmGuestIdentityMapper;
import com.filemate.server.mapper.FmUserMapper;
import com.filemate.server.service.IUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class UserServiceImpl implements IUserService {

    private final FmUserMapper userMapper;
    private final FmGuestIdentityMapper guestMapper;

    @Override
    public PrincipalInfoDTO getPrincipal(String principalType, Long id) {
        if ("ACCOUNT".equals(principalType)) {
            FmUser user = userMapper.selectById(id);
            if (user == null) return null;
            return PrincipalInfoDTO.builder()
                    .principalType("ACCOUNT")
                    .displayName(user.getDisplayName())
                    .serverAiKey(true)
                    .build();
        }
        FmGuestIdentity guest = guestMapper.selectById(id);
        if (guest == null) return null;
        return PrincipalInfoDTO.builder()
                .principalType("GUEST")
                .displayName(guest.getDisplayName())
                .serverAiKey(false)
                .build();
    }
}
