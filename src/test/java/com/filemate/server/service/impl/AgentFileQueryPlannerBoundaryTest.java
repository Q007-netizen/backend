package com.filemate.server.service.impl;

import com.filemate.server.mapper.FmMessageMapper;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertFalse;

class AgentFileQueryPlannerBoundaryTest {

    @Test
    void firstStageHasNoMessageMapperDependency() {
        boolean dependsOnMessageMapper = Arrays.stream(
                        AgentFileQueryPlannerServiceImpl.class.getDeclaredFields()
                )
                .map(Field::getType)
                .anyMatch(FmMessageMapper.class::isAssignableFrom);

        // 第一阶段没有消息 Mapper，即使未来调整实现也不能把同一命令写入两次会话历史。
        assertFalse(dependsOnMessageMapper);
    }
}
