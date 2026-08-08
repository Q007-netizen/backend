package com.filemate.server.enums;

/**
 * 第二阶段模型可以提出的动作白名单。
 */
public enum AgentAction {
    SEARCH,
    RENAME,
    MOVE,
    MOVE_TO_TRASH,
    TOGGLE_FAVORITE,
    CREATE_VIRTUAL_CATEGORY,
    ADD_TO_VIRTUAL_CATEGORY,
    REMOVE_FROM_VIRTUAL_CATEGORY,
    CLEANUP_SUGGESTION,
    ANSWER_ONLY;

    public boolean isMutation() {
        return this != SEARCH && this != CLEANUP_SUGGESTION && this != ANSWER_ONLY;
    }
}
