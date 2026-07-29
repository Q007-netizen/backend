package com.filemate.server.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.filemate.server.domain.po.FmConversation;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface FmConversationMapper extends BaseMapper<FmConversation> {
}
