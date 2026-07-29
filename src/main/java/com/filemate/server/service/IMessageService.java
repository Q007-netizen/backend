package com.filemate.server.service;

import com.filemate.server.domain.vo.MessageVO;
import com.filemate.server.domain.query.CursorPage;

/**
 * 消息服务接口。
 */
public interface IMessageService {

    /** 分页查询消息列表 */
    CursorPage<MessageVO> list(String conversationId, String cursor, int limit,
                                Long principalId, String principalType);
}
