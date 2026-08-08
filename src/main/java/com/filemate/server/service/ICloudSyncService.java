package com.filemate.server.service;

import com.filemate.server.domain.dto.BaselineCompleteDTO;
import com.filemate.server.domain.dto.BaselineCategoriesDTO;
import com.filemate.server.domain.dto.BaselineFilesDTO;
import com.filemate.server.domain.dto.BaselineStartDTO;
import com.filemate.server.domain.dto.DeviceRegistrationDTO;
import com.filemate.server.domain.vo.BaselineBatchVO;
import com.filemate.server.domain.vo.DeviceSyncStateVO;

public interface ICloudSyncService {
    DeviceSyncStateVO registerDevice(DeviceRegistrationDTO request, Long principalId, String principalType);
    DeviceSyncStateVO getSyncState(String deviceId, Long principalId, String principalType);
    DeviceSyncStateVO startBaseline(BaselineStartDTO request, Long principalId, String principalType);
    BaselineBatchVO uploadBaselineFiles(BaselineFilesDTO request, Long principalId, String principalType);
    BaselineBatchVO uploadBaselineCategories(BaselineCategoriesDTO request, Long principalId, String principalType);
    DeviceSyncStateVO completeBaseline(BaselineCompleteDTO request, Long principalId, String principalType);
}
