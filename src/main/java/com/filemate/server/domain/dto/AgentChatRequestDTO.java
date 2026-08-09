package com.filemate.server.domain.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data// 自动生成 getter 和 setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentChatRequestDTO {

    /** 新版 Android 为每次最终可见消息交换生成的幂等 UUID。 */
    @NotBlank(message = "客户端消息 ID 不能为空")
    @Pattern(
            regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$",
            message = "客户端消息 ID 必须是 UUID"
    )
    private String clientMessageId;

    @NotBlank(message = "问题不能为空")// 问题不能为空
    @Size(max = 4000)// 长度不能超过 4000 个字符
    private String question;

    /**
     * 设备id
     */
@NotBlank(message = "设备 ID 不能为空")
@Pattern(
    regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$",
    message = "设备 ID 必须是 UUID"
)
    private String deviceId;

    /**
     * 用户从候选文件中明确选择的稳定文件 UUID。
     * 非空时供文件操作智能体解析精确目标，优先级高于自然语言推断。
     */
    @Size(max = 30, message = "选择的文件不能超过 30 个")
    private List<
            @NotBlank(message = "文件 UID 不能为空")
            @Pattern(
                    regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$",
                    message = "文件 UID 必须是 UUID"
            ) String> selectedFileUids;

    /** 已上传且解析完成的会话附件。附件仅作为只读语义上下文。 */
    @Size(max = 5, message = "附件不能超过 5 个")
    private List<
            @NotBlank(message = "附件 ID 不能为空")
            @Pattern(
                    regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$",
                    message = "附件 ID 必须是 UUID"
            ) String> attachmentIds;

    /** 本次最终可见回复的表达风格；不参与路由和结构化意图安全规则。 */
    private com.filemate.server.enums.AgentTone assistantTone;

    @Size(max = 300)
    private String customToneInstruction;

    @Pattern(
            regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$",
            message = "客户端请求 ID 必须是 UUID"
    )
    private String clientRequestId;

    @Size(max = 35)
    private String locale;

    @Size(max = 64)
    private String timezone;

    @Size(max = 64)
    private String clientNow;

    /** Identifies the trusted first-stage activity plan for a second-stage chat request. */
    @Pattern(
            regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$",
            message = "activityQueryPlanId must be a UUID"
    )
    private String activityQueryPlanId;

    /** Read-only timeline rows selected locally by Android from the trusted activity plan. */
    @Size(max = 30, message = "activityCandidates cannot contain more than 30 items")
    @Valid
    private List<ActivityCandidateDTO> activityCandidates;

    @Size(max = 100)
    @Valid
    private List<VirtualCategorySummaryDTO> virtualCategories;
}
