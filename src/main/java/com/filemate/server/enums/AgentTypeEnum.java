package com.filemate.server.enums;

import cn.hutool.core.util.EnumUtil;
import lombok.Getter;

/**
 * 智能体类型
 */
@Getter
public enum AgentTypeEnum {
    ROUTE("ROUTE", "路由智能体"),
    FIND("FIND", "文件查找智能体"),
    COPY("COPY", "文件复制智能体"),
    MOVE("MOVE", "文件移动智能体"),
    MKDIR("MKDIR", "创建目录智能体"),
    RENAME("RENAME", "文件重命名智能体"),
    DELETE_DIR("DELETE_DIR", "删除目录智能体"),
    DELETE_FILE("DELETE_FILE", "删除文件智能体"),
    CHAT("CHAT", "聊天智能体");


    private final String agentName;
    private final String desc;//描述

    AgentTypeEnum(String agentName, String desc) {
        this.agentName = agentName;
        this.desc = desc;
    }

    @Override
    public String toString() {
        return this.name();
    }


    /**
     * 通过智能体的名称查找枚举
     */
    public static AgentTypeEnum agentNameOf(String agentName) {
        return EnumUtil.getBy(AgentTypeEnum::getAgentName, agentName);
    }

}

