package com.filemate.server.domain.dto;

import com.filemate.server.enums.AgentTone;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class SendMessageDTO {

    @NotBlank
    @Pattern(regexp = "^[0-9a-fA-F-]{36}$", message = "必须是 UUID") //regexp = "^[0-9a-fA-F-]{36}$"意思是匹配一个长度为36的字符串，且只包含0-9、a-f、A-F和连字符“-”，即UUID的标准格式。
    private String clientMessageId;// 客户端消息 ID，必须是 UUID

    @NotBlank
    @Size(max = 10000)
    private String content;// 消息内容

    @Size(max = 5)
    private List<
            @NotBlank
            @Pattern(regexp = "^[0-9a-fA-F-]{36}$", message = "附件 ID 必须是 UUID")//message = "附件 ID 必须是 UUID"作用是当验证失败时，返回的错误信息。
            String> attachmentIds = new ArrayList<>();// 附件 ID

    @Size(max = 30)
    @Valid
    private List<CandidateFileDTO> candidateFiles = new ArrayList<>();// 候选文件

    @Size(max = 30)
    @Valid
    private List<ActivityCandidateDTO> activityCandidates = new ArrayList<>();

    /**
     * 第一阶段返回的查询计划 ID；保持可选以兼容旧版 Android。
     */
    @Pattern(
            regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-"
                    + "[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$",
            message = "查询计划 ID 必须是合法 UUID"
    )
    private String queryPlanId;// 查询计划 ID

    @Pattern(
            regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-"
                    + "[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$",
            message = "活动查询计划 ID 必须是合法 UUID"
    )
    private String activityQueryPlanId;// 活动查询计划 ID

    /**
     * 由客户端为本次回复选择的表达风格；默认值兼容尚未传递该字段的旧客户端。
     */
    private AgentTone assistantTone = AgentTone.HUMOROUS;

    @Size(max = 300)
    private String customToneInstruction;// 自定义表达风格指令

    @NotBlank
    @Pattern(
            regexp = "^(ANSWER_ONLY|PLAN_ONLY|ANSWER_AND_PLAN)$",
            message = "必须是 ANSWER_ONLY、PLAN_ONLY 或 ANSWER_AND_PLAN"
    )
    private String responseMode;// 响应模式
}
