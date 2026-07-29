package com.filemate.server.service;

import com.filemate.server.domain.dto.SyncChangesDTO;
import com.filemate.server.domain.vo.SyncChangesVO;

public interface ICloudIncrementalSyncService {
    SyncChangesVO applyChanges(SyncChangesDTO request, Long principalId, String principalType);
}
