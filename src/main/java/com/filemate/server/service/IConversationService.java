package com.filemate.server.service;

import com.filemate.server.domain.dto.CreateConversationDTO;
import com.filemate.server.domain.dto.UpdateConversationDTO;
import com.filemate.server.domain.vo.ConversationVO;
import com.filemate.server.domain.vo.MessageVO;
import com.filemate.server.domain.query.CursorPage;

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
}
