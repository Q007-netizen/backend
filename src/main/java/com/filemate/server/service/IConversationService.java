package com.filemate.server.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.filemate.server.domain.dto.CreateConversationDTO;
import com.filemate.server.domain.dto.UpdateConversationDTO;
import com.filemate.server.domain.po.FmConversation;
import com.filemate.server.domain.vo.ConversationVO;
import com.filemate.server.domain.vo.MessageVO;
import com.filemate.server.domain.query.CursorPage;
import org.apache.poi.ss.formula.functions.T;

import java.util.List;

/**
 * 对话服务接口。
 */
public interface IConversationService {

    /** 创建对话 */
    ConversationVO create(CreateConversationDTO dto, Long principalId, String principalType);

    /** 分页查询对话列表 */
    CursorPage<ConversationVO> list(String cursor, int limit, Long principalId, String principalType);

    /** 对话详情 */
    ConversationVO get(String conversationId, Long principalId, String principalType);

    /** 修改对话（标题/归档） */
    void update(String conversationId, UpdateConversationDTO dto, Long principalId, String principalType);

    /** 软删除对话 */
    void delete(String conversationId, Long principalId, String principalType);

    /** 更新会话时间 */
    void updateConversationTime(String conversationId);

    /** 查询对话消息列表 */
    List<String> list(QueryWrapper<FmConversation> queryWrapper);

    /** 根据会话id查询agentidentity */
    int getAgentIdentity(String conversationId);

    /** 修改会话标题 */
    void updateTitle(String conversationId, String title, Long principalId, String principalType);
}
