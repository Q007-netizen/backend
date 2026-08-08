package com.filemate.server.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.filemate.server.domain.po.FmMessageFileRef;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface FmMessageFileRefMapper
        extends BaseMapper<FmMessageFileRef> {

    // ════════════════════════════════════════════════════════════════════
    // 【新增 2026-08-06】上一轮文件列表上下文
    // 查询会话中最近一条带 SEARCH_RESULT 文件引用（且未删除）的
    // ASSISTANT 消息 id。供 ConversationFileListContext 加载"用户刚看到的
    // 文件列表"，使变更智能体能解析"第三个"这类序号引用。
    // ════════════════════════════════════════════════════════════════════
    @Select("SELECT MAX(r.message_id) FROM fm_message_file_ref r " +
            "JOIN fm_message m ON r.message_id = m.id " +
            "WHERE m.conversation_id = #{conversationId} " +
            "AND r.device_id = #{deviceId} " +
            "AND r.reference_type = 'SEARCH_RESULT' " +
            "AND m.deleted_at IS NULL")
    Long selectLatestSearchResultMessageId(
            @Param("conversationId") Long conversationId,
            @Param("deviceId") Long deviceId
    );

    @Select("SELECT * FROM fm_message_file_ref " +
            "WHERE message_id = #{messageId} AND device_id = #{deviceId} " +
            "ORDER BY item_index ASC")
    List<FmMessageFileRef> selectByMessageAndDevice(
            @Param("messageId") Long messageId,
            @Param("deviceId") Long deviceId
    );
}
