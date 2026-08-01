package com.filemate.server.agent;

import cn.hutool.core.util.IdUtil;
import com.filemate.server.enums.AgentTone;
import com.filemate.server.service.AgentPromptBuilder;
import com.filemate.server.service.AgentTonePromptResolver;
import com.filemate.server.service.DeepSeekClientFactory;
import com.filemate.server.service.IConversationService;
import jakarta.annotation.Resource;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.api.Advisor;

public abstract class AbstractAgent implements Agent {
    @Resource
    private IConversationService conversationService;
    @Resource
    private DeepSeekClientFactory clientFactory;
    protected static final String DEEPSEEK_MODEL = "deepseek-v4-flash";
    @Resource
    private AgentPromptBuilder agentPromptBuilder;
    @Resource
    private AgentTonePromptResolver tonePromptResolver;//语气解析器
    @Resource
    private Advisor messageChatMemoryAdvisor;

/**
 * 抽象智能体类，提供默认的实现。
 */
    @Override
    public String process(String conversationId,
                String request,
                String deepSeekApiKey,
                Long deviceId,
                String principalType) { // 用户类型
            //生成请求 ID
            String requestId = this.generateRequestId();
            //更新会话时间
            conversationService.updateConversationTime(conversationId);
            //构建ChatClient请求对象
            ChatClient chatClient = clientFactory.create(principalType, deepSeekApiKey, DEEPSEEK_MODEL);
            //调用大模型，获取大模型输出内容
            String response = chatClient.prompt()
                    .system(this.buildSystemMessage(conversationId))
                    .advisors(a -> a.advisors(messageChatMemoryAdvisor)  // 显式加入，不管 ACCOUNT 还是访客都生效
                            .param("chat_memory_conversation_id", conversationId))
                    .user(request)//构建用户输入
                    .call()
                    .content();
            //更新会话时间
            conversationService.updateConversationTime(conversationId);
            return response;
        }

    /**
     * 拼接完整的 system prompt = agent 提示词 + 语气指令。
     */
    protected String buildSystemMessage(String conversationId) {
        // ① Agent 专属提示词（子类覆盖 systemMessage() 从 txt 文件提供）
        String agentPrompt = this.systemMessage();

        // ② 从会话读取语气数字编码 → 枚举
        int toneCode = conversationService.getAgentIdentity(conversationId);
        AgentTone tone = AgentTone.fromCode(toneCode);

        // ③ 自定义语气指令（数据库字段落地后替换 null）
        String customInstruction = null;

        // ④ 解析语气文本
        String tonePrompt = tonePromptResolver.resolve(tone, customInstruction);

        // ⑤ 拼接
        return agentPrompt + "\n\n" + tonePrompt;
    }

    /**
     * 生成请求ID
     *
     * @return 请求ID
     */
    private String generateRequestId() {
        return IdUtil.fastSimpleUUID();
    }
}
