package com.filemate.server.service;

import com.filemate.server.domain.dto.FileQueryPlanRequestDTO;
import com.filemate.server.domain.vo.FileQueryPlanVO;

public interface IAgentFileQueryPlannerService {

    FileQueryPlanVO createPlan(
            FileQueryPlanRequestDTO request,
            String deepSeekApiKey,
            Long principalId,
            String principalType
    );
}
