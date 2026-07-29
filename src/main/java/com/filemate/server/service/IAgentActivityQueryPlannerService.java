package com.filemate.server.service;

import com.filemate.server.domain.dto.FileQueryPlanRequestDTO;
import com.filemate.server.domain.vo.ActivityQueryPlanVO;

public interface IAgentActivityQueryPlannerService {

    ActivityQueryPlanVO createPlan(
            FileQueryPlanRequestDTO request,
            String deepSeekApiKey,
            Long principalId,
            String principalType
    );
}
