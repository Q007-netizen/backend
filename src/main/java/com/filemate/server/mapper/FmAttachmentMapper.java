package com.filemate.server.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.filemate.server.domain.po.FmAttachment;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface FmAttachmentMapper extends BaseMapper<FmAttachment> {
}
