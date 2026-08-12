package com.filemate.server.agent;

import com.filemate.server.config.AIProperties;
import com.filemate.server.domain.dto.RenameIntentDTO;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.enums.AgentAction;
import com.filemate.server.enums.AgentTypeEnum;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class RenameAgent extends AbstractFileMutationAgent<RenameIntentDTO> {

    @Resource
    private AIProperties aiProperties;

    @Override protected Class<RenameIntentDTO> intentType() { return RenameIntentDTO.class; }
    @Override protected AgentAction action() { return AgentAction.RENAME; }
    @Override protected boolean supportsMultipleTargets() { return false; }
    @Override protected String operationLabel() { return "重命名"; }
    @Override protected Map<String, Object> parameters(RenameIntentDTO intent) {
        return intent.getNewName() == null ? Map.of() : Map.of("newName", intent.getNewName());
    }
    @Override protected String summary(List<FmCloudFileIndex> files, RenameIntentDTO intent) {
        return "将“" + files.get(0).getDisplayName() + "”重命名为“" + intent.getNewName() + "”";
    }
    @Override protected String confirmationAnswer(List<FmCloudFileIndex> files, RenameIntentDTO intent) {
        return "已找到目标文件，确认后会将它重命名为“" + intent.getNewName() + "”。";
    }
    @Override public String systemMessage() { return aiProperties.getSystemMessage("rename"); }
    @Override public AgentTypeEnum getAgentType() { return AgentTypeEnum.RENAME; }
}
