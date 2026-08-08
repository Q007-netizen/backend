package com.filemate.server.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.filemate.server.domain.po.FmClientDevice;
import com.filemate.server.mapper.FmClientDeviceMapper;
import com.filemate.server.service.IDeviceResolutionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;

@Service
@RequiredArgsConstructor
public class DeviceResolutionServiceImpl implements IDeviceResolutionService {

    private final FmClientDeviceMapper clientDeviceMapper;

    @Override
    public Long resolveOwnedInternalId(String devicePublicId, Long principalId, String principalType) {
        if (principalId == null || principalType == null) {
            return null;
        }

        LambdaQueryWrapper<FmClientDevice> q = new LambdaQueryWrapper<>();
        if ("ACCOUNT".equals(principalType)) {
            q.eq(FmClientDevice::getUserId, principalId);
            q.isNull(FmClientDevice::getGuestId);
        } else if ("GUEST".equals(principalType)) {
            q.eq(FmClientDevice::getGuestId, principalId);
            q.isNull(FmClientDevice::getUserId);
        } else {
            return null;
        }
        q.eq(FmClientDevice::getPublicId, devicePublicId);
        q.isNull(FmClientDevice::getRevokedAt);

        FmClientDevice devices = clientDeviceMapper.selectOne(q);
        return devices != null ? devices.getId() : null;// Return the device ID if found, otherwise return null
    }

    @Override
    public String resolvePublicId(Long internalDeviceId) {
        if (internalDeviceId == null) {
            return null;
        }

        FmClientDevice device = clientDeviceMapper.selectById(internalDeviceId);
        return device == null ? null : device.getPublicId();
    }
}
