package com.filemate.server.service;

import com.filemate.server.domain.dto.CandidateFileDTO;
import com.filemate.server.domain.dto.SendMessageDTO;
import com.filemate.server.domain.po.FmAttachment;
import com.filemate.server.domain.po.FmConversation;
import com.filemate.server.domain.po.FmMessage;
import com.filemate.server.domain.vo.FileQueryPlanVO;
import com.filemate.server.enums.AgentTone;
import com.filemate.server.enums.FileQueryIntent;
import com.filemate.server.mapper.FmMessageMapper;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentPromptBuilderTest {

    @Test
    void buildsUnifiedPromptWithSchemaHistoryCandidatesAndAttachments() throws Exception {
        FmMessageMapper messageMapper = mock(FmMessageMapper.class);
        ObjectMapper objectMapper = new ObjectMapper();
        AgentPromptBuilder builder = new AgentPromptBuilder(
                messageMapper,
                objectMapper,
                new AgentTonePromptResolver()
        );

        FmMessage completed = message(1L, "USER", "上一轮已完成的问题", "COMPLETED");
        FmMessage pending = message(2L, "ASSISTANT", "不应进入 Prompt 的占位内容", "PENDING");
        // Mapper 按 ID 倒序返回，Builder 会恢复为正常对话顺序。
        when(messageMapper.selectList(any())).thenReturn(List.of(pending, completed));

        FmConversation conversation = new FmConversation();
        conversation.setId(10L);

        SendMessageDTO request = new SendMessageDTO();
        request.setContent("请整理下载目录");
        request.setResponseMode("ANSWER_AND_PLAN");
        request.setAssistantTone(AgentTone.PROFESSIONAL);

        CandidateFileDTO candidate = new CandidateFileDTO();
        candidate.setLocalId(101L);
        candidate.setDisplayName("report.pdf");

        FmAttachment attachment = new FmAttachment();
        attachment.setOriginalName("说明.txt");
        attachment.setSummaryText("附件中的整理规则");

        FileQueryPlanVO queryPlan = FileQueryPlanVO.builder()
                .queryPlanId("plan-id")
                .intent(FileQueryIntent.SEARCH)
                .keywords(List.of("report"))
                .categories(List.of())
                .favoriteOnly(false)
                .limit(10)
                .confidence(0.9)
                .build();
        AgentPromptBuilder.AgentPrompt prompt = builder.build(
                conversation,
                3L,
                request,
                List.of(candidate),
                List.of(attachment),
                new FileQueryPlanCache.ResolvedQueryPlan(queryPlan, "查找报告")
        );

        assertTrue(prompt.system().contains("propose_file_plan"));
        assertTrue(prompt.system().contains("MOVE_TO_TRASH"));
        assertTrue(prompt.system().contains("requiresConfirmation"));
        assertTrue(prompt.system().contains("affectedFileIds"));
        assertTrue(prompt.system().contains("回答编程、学习、写作和日常知识等通用问题"));
        assertTrue(prompt.system().contains("与文件操作无关的通用问答必须将 plan 设为 null"));
        assertTrue(prompt.system().contains("用户当前选择的回复语气：PROFESSIONAL"));
        assertTrue(prompt.system().contains("语气专业、严谨、客观"));
        assertFalse(prompt.system().contains("像会办事、懂分寸、偶尔嘴贫的好朋友"));

        assertTrue(prompt.user().contains("ANSWER_AND_PLAN"));
        assertTrue(prompt.user().contains("请整理下载目录"));
        assertTrue(prompt.user().contains("上一轮已完成的问题"));
        assertFalse(prompt.user().contains("不应进入 Prompt 的占位内容"));
        assertTrue(prompt.user().contains("第一阶段原始命令：查找报告"));
        assertTrue(prompt.user().contains("\"queryPlanId\":\"plan-id\""));
        assertTrue(prompt.user().contains("\"localId\":101"));
        assertTrue(prompt.user().contains("report.pdf"));
        assertTrue(prompt.user().contains("说明.txt"));
        assertTrue(prompt.user().contains("附件中的整理规则"));
    }

    private static FmMessage message(Long id, String role, String content, String status) {
        FmMessage message = new FmMessage();
        message.setId(id);
        message.setRole(role);
        message.setContent(content);
        message.setStatus(status);
        return message;
    }
}
