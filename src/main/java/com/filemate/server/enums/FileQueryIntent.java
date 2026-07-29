package com.filemate.server.enums;

/**
 * 第一阶段可识别的用户意图，名称必须与 Android 协议保持一致。
 */
public enum FileQueryIntent {
    SEARCH,
    OPEN,
    RENAME,
    MOVE_TO_TRASH,
    TOGGLE_FAVORITE,
    ADD_TO_VIRTUAL_CATEGORY,
    REMOVE_FROM_VIRTUAL_CATEGORY
}
