package com.filemate.server.agent;

import com.filemate.server.config.AIProperties;
import com.filemate.server.domain.dto.MoveIntentDTO;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.enums.AgentAction;
import com.filemate.server.enums.AgentTypeEnum;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class MoveAgent extends AbstractFileMutationAgent<MoveIntentDTO> {

    @Resource private AIProperties aiProperties;

    @Override protected boolean requiresModelForExactSelection() { return false; }
    @Override protected MoveIntentDTO defaultIntent() {
        MoveIntentDTO intent = new MoveIntentDTO();
        intent.setAction(AgentAction.MOVE.name());
        return intent;
    }
    @Override protected Class<MoveIntentDTO> intentType() { return MoveIntentDTO.class; }
    @Override protected AgentAction action() { return AgentAction.MOVE; }
    @Override protected boolean supportsMultipleTargets() { return true; }
    @Override protected String operationLabel() { return "移动"; }
    @Override protected Map<String, Object> parameters(MoveIntentDTO intent) {
        return Map.of("targetMode", "USER_PICKER");
    }
    @Override protected String summary(List<FmCloudFileIndex> files, MoveIntentDTO intent) {
        return "移动 " + files.size() + " 个文件到用户选择的目录";
    }
    @Override protected String confirmationAnswer(List<FmCloudFileIndex> files, MoveIntentDTO intent) {
        return "已准备 " + files.size() + " 个文件，确认后 Android 将打开系统目录选择器。";
    }
    @Override public String systemMessage() { return aiProperties.getSystemMessage("move"); }
    @Override public AgentTypeEnum getAgentType() { return AgentTypeEnum.MOVE; }
}
