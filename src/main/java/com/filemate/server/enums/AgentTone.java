package com.filemate.server.enums;

import lombok.Getter;

@Getter
public enum AgentTone {

    FRIENDLY(0),
    HUMOROUS(1),
    PLAYFUL(2),
    PROFESSIONAL(3),
    CONCISE(4),
    CUSTOM(5);

    private final int code;

    AgentTone(int code) {
        this.code = code;
    }

    /**
     * 根据数据库存储的数字编码还原枚举。
     */
    public static AgentTone fromCode(int code) {
        for (AgentTone tone : values()) {
            if (tone.code == code) {
                return tone;
            }
        }
        return FRIENDLY;
    }
}
