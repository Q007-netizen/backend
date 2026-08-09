package com.filemate.server.domain.vo;

import com.filemate.server.enums.AgentTypeEnum;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import lombok.Value;

import java.util.List;

@Value
@Builder
@RequiredArgsConstructor
public class AgentChatResponseVO {

    /** 最终可见交换对应的服务端消息 ID；Activity 查询计划响应为空。 */
    String userMessageId;

    /** 最终持久化后的助手消息；Activity 查询计划响应为空。 */
    MessageVO assistantMessage;

    /**
     * ANSWER：直接显示答案
     * LOCAL_ACTIVITY_QUERY_PLAN：Android 根据受限计划查询本地活动时间线
     */
    String responseType;

    AgentTypeEnum route;//路由

    /**
     * 普通聊天结果；Activity 查询计划模式下可以为空。
     */
    String answer;

    /**
     * Activity 本地时间线查询计划；其他响应模式下可以为空。
     */
    /** Android 在本地 Room 时间线中执行的只读查询计划。 */
    ActivityQueryPlanVO activityQueryPlan;

    /**
     * 等待 Android 确认或执行的文件操作计划。
     */
    AgentPlanVO plan;

    /**
     * 搜索到的文件列表；普通聊天模式下可以为空。
     */
    List<AgentFileVO> files;
}
