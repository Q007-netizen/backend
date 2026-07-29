package com.filemate.server.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.filemate.server.domain.dto.ActivityCandidateDTO;
import com.filemate.server.domain.dto.CandidateFileDTO;
import com.filemate.server.domain.dto.SendMessageDTO;
import com.filemate.server.domain.po.FmAttachment;
import com.filemate.server.domain.po.FmConversation;
import com.filemate.server.domain.po.FmMessage;
import com.filemate.server.mapper.FmMessageMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 统一构造 Agent 的系统指令和用户上下文，避免普通请求与流式请求使用不同的提示词。
 */
@Component
@RequiredArgsConstructor
public class AgentPromptBuilder {

    private static final int MAX_HISTORY_MESSAGES = 20;
    private static final int MAX_HISTORY_CONTENT_LENGTH = 2_000;
    private static final int MAX_ATTACHMENT_CONTENT_LENGTH = 12_000;
    private static final int MAX_USER_PROMPT_LENGTH = 50_000;

    /**
     * 工具输入 Schema 同时约束模型的动作范围和字段类型；服务端仍会再次校验模型输出。
     */
    private static final String SYSTEM_PROMPT = """
            你是 FileMate Android 文件管家 Agent。
            你只能根据本次提供的候选文件、附件解析内容和最近对话回答，不得编造手机中的文件。
            你不能直接操作文件，只能提出操作计划，由 Android 客户端确认并执行。
            “活动候选 JSON”是 Android 从本地时间线筛选出的真实记录，可用于回答打开、新增、修改、
            收藏、移动、删除等历史问题。不得编造候选之外的活动。
            必须只返回一个 JSON 对象，不要使用 Markdown 代码块，也不要输出额外说明。

            可用工具：propose_file_plan
            工具输入 Schema：
            {
              "type": "object",
              "additionalProperties": false,
              "required": ["action", "summary", "affectedFileIds", "parameters", "requiresConfirmation"],
              "properties": {
                "action": {
                  "type": "string",
                  "enum": ["SEARCH", "RENAME", "MOVE", "MOVE_TO_TRASH", "TOGGLE_FAVORITE", "ADD_TO_VIRTUAL_CATEGORY", "REMOVE_FROM_VIRTUAL_CATEGORY", "CLEANUP_SUGGESTION", "ANSWER_ONLY"]
                },
                "summary": {"type": "string"},
                "reason": {"type": ["string", "null"]},
                "affectedFileIds": {
                  "type": "array",
                  "items": {"type": "integer"}
                },
                "parameters": {"type": "object"},
                "requiresConfirmation": {"type": "boolean"}
              }
            }

            返回 JSON 格式：
            {
              "answer": "给用户的中文回答",
              "plan": null 或 propose_file_plan 的工具输入对象
            }

            affectedFileIds 只能使用“候选文件 JSON”中真实存在的 localId。
            除 SEARCH、ANSWER_ONLY 和 CLEANUP_SUGGESTION 外，所有文件变更计划必须设置 requiresConfirmation=true。
            文件变更参数必须遵守：
            - RENAME：只操作一个文件，parameters={"newName":"新文件名"}。
            - MOVE：parameters={"targetMode":"USER_PICKER"}，禁止返回 URI、路径或目录 ID；
              真实目标目录由 Android 在用户确认后通过系统目录选择器取得。
            - MOVE_TO_TRASH：parameters={}。
            - TOGGLE_FAVORITE：必须表达目标状态，
              parameters={"favorite":true} 表示收藏，false 表示取消收藏。
            - ADD_TO_VIRTUAL_CATEGORY：优先使用用户说出的 categoryName，
              parameters={"categoryName":"分类名","createIfMissing":true}。
            - REMOVE_FROM_VIRTUAL_CATEGORY：提供 categoryId 或 categoryName，
              createIfMissing 必须为 false。
            当信息不足或没有合适候选文件时，不得猜测文件 ID，应返回说明并将 plan 设为 null。
            """;

    private final FmMessageMapper messageMapper;
    private final ObjectMapper objectMapper;

    /**
     * 构建一次模型调用所需的完整 Prompt。API Key 等认证信息不得进入 Prompt。
     */
    public AgentPrompt build(
            FmConversation conversation,
            Long currentUserMessageId,
            SendMessageDTO request,
            List<CandidateFileDTO> candidates,
            List<FmAttachment> attachments
    ) throws JacksonException {
        return build(
                conversation,
                currentUserMessageId,
                request,
                candidates,
                attachments,
                null
        );
    }

    public AgentPrompt build(
            FmConversation conversation,
            Long currentUserMessageId,
            SendMessageDTO request,
            List<CandidateFileDTO> candidates,
            List<FmAttachment> attachments,
            FileQueryPlanCache.ResolvedQueryPlan resolvedQueryPlan
    ) throws JacksonException {
        return build(
                conversation,
                currentUserMessageId,
                request,
                candidates,
                attachments,
                resolvedQueryPlan,
                Collections.emptyList(),
                null
        );
    }

    public AgentPrompt build(
            FmConversation conversation,
            Long currentUserMessageId,
            SendMessageDTO request,
            List<CandidateFileDTO> candidates,
            List<FmAttachment> attachments,
            FileQueryPlanCache.ResolvedQueryPlan resolvedQueryPlan,
            List<ActivityCandidateDTO> activityCandidates,
            ActivityQueryPlanCache.ResolvedActivityQueryPlan resolvedActivityQueryPlan
    ) throws JacksonException {
        StringBuilder userPrompt = new StringBuilder();
        userPrompt.append("响应模式：").append(request.getResponseMode()).append('\n');
        userPrompt.append("用户请求：").append(request.getContent().trim()).append("\n\n");

        appendHistory(userPrompt, conversation.getId(), currentUserMessageId);

        if (resolvedQueryPlan != null) {
            userPrompt.append("第一阶段原始命令：")
                    .append(resolvedQueryPlan.originalContent())
                    .append('\n');
            userPrompt.append("已校验的第一阶段查询计划 JSON：\n")
                    .append(objectMapper.writeValueAsString(resolvedQueryPlan.plan()))
                    .append("\n\n");
        }

        if (resolvedActivityQueryPlan != null) {
            userPrompt.append("第一阶段活动查询原始命令：")
                    .append(resolvedActivityQueryPlan.originalContent())
                    .append('\n');
            userPrompt.append("已校验的第一阶段活动查询计划 JSON：\n")
                    .append(objectMapper.writeValueAsString(
                            resolvedActivityQueryPlan.plan()))
                    .append("\n\n");
        }

        List<CandidateFileDTO> safeCandidates =
                candidates == null ? Collections.emptyList() : candidates;
        userPrompt.append("候选文件 JSON：\n")
                .append(objectMapper.writeValueAsString(safeCandidates))
                .append("\n\n");

        List<ActivityCandidateDTO> safeActivities =
                activityCandidates == null ? Collections.emptyList() : activityCandidates;
        userPrompt.append("活动候选 JSON：\n")
                .append(objectMapper.writeValueAsString(safeActivities))
                .append("\n\n");

        appendAttachments(
                userPrompt,
                attachments == null ? Collections.emptyList() : attachments
        );
        return new AgentPrompt(SYSTEM_PROMPT, limit(userPrompt.toString(), MAX_USER_PROMPT_LENGTH));
    }

    private void appendHistory(
            StringBuilder prompt,
            Long conversationId,
            Long currentUserMessageId
    ) {
        List<FmMessage> history = new ArrayList<>(messageMapper.selectList(
                new LambdaQueryWrapper<FmMessage>()
                        .eq(FmMessage::getConversationId, conversationId)
                        .ne(FmMessage::getId, currentUserMessageId)
                        .isNull(FmMessage::getDeletedAt)
                        .orderByDesc(FmMessage::getId)
                        .last("LIMIT " + MAX_HISTORY_MESSAGES)
        ));
        Collections.reverse(history);

        boolean headingWritten = false;
        for (FmMessage message : history) {
            // 未完成的占位消息不应成为模型记忆，避免把空响应或半成品带入下一轮。
            if ("PENDING".equals(message.getStatus()) || message.getContent() == null) {
                continue;
            }
            if (!headingWritten) {
                prompt.append("最近对话：\n");
                headingWritten = true;
            }
            prompt.append(message.getRole()).append(": ")
                    .append(limit(message.getContent(), MAX_HISTORY_CONTENT_LENGTH))
                    .append('\n');
        }
        if (headingWritten) {
            prompt.append('\n');
        }
    }

    private void appendAttachments(StringBuilder prompt, List<FmAttachment> attachments) {
        if (attachments.isEmpty()) {
            prompt.append("附件解析内容：无\n");
            return;
        }

        prompt.append("附件解析内容：\n");
        for (FmAttachment attachment : attachments) {
            prompt.append("文件名：").append(attachment.getOriginalName()).append('\n')
                    .append(limit(attachment.getSummaryText(), MAX_ATTACHMENT_CONTENT_LENGTH))
                    .append("\n---\n");
        }
    }

    private static String limit(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    /**
     * 分离 system/user 两个角色，调用方不再自行拼接或复制系统规则。
     */
    public record AgentPrompt(String system, String user) {
    }
}
