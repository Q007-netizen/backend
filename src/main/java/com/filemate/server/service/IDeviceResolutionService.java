package com.filemate.server.service;

import java.util.List;

public interface IDeviceResolutionService {

    /**
     * 根据公共设备ID和所有者ID解析出对应的内部设备ID
     *
     * @param devicePublicId 公共设备ID
     * @param principalId 所有者ID
     * @param principalType 所有者类型
     * @return 对应的内部设备ID，如果不存在则返回null
     */
    Long resolveOwnedInternalId(String devicePublicId, Long principalId, String principalType);
    /**
     * 根据内部设备ID解析出对应的公共设备ID
     *
     * @param internalDeviceId 内部设备ID
     * @return 对应的公共设备ID，如果不存在则返回null
     */
    String resolvePublicId(Long internalDeviceId);
}
