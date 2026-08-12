package com.filemate.server.agent;

import com.filemate.server.config.AIProperties;
import com.filemate.server.domain.dto.FavoriteIntentDTO;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.enums.AgentAction;
import com.filemate.server.enums.AgentTypeEnum;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class FavoriteAgent extends AbstractFileMutationAgent<FavoriteIntentDTO> {

    @Resource private AIProperties aiProperties;

    @Override protected Class<FavoriteIntentDTO> intentType() { return FavoriteIntentDTO.class; }
    @Override protected AgentAction action() { return AgentAction.TOGGLE_FAVORITE; }
    @Override protected boolean supportsMultipleTargets() { return true; }
    @Override protected String operationLabel() { return "收藏状态设置"; }
    @Override protected Map<String, Object> parameters(FavoriteIntentDTO intent) {
        return intent.getFavorite() == null ? Map.of() : Map.of("favorite", intent.getFavorite());
    }
    @Override protected String summary(List<FmCloudFileIndex> files, FavoriteIntentDTO intent) {
        return (Boolean.TRUE.equals(intent.getFavorite()) ? "收藏 " : "取消收藏 ") + files.size() + " 个文件";
    }
    @Override protected String confirmationAnswer(List<FmCloudFileIndex> files, FavoriteIntentDTO intent) {
        return "确认后会将 " + files.size() + " 个文件设置为"
                + (Boolean.TRUE.equals(intent.getFavorite()) ? "已收藏。" : "未收藏。");
    }
    @Override public String systemMessage() { return aiProperties.getSystemMessage("favorite"); }
    @Override public AgentTypeEnum getAgentType() { return AgentTypeEnum.FAVORITE; }
}
