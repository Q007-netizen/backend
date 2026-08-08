package com.filemate.server.service;

import com.filemate.server.domain.dto.FileQueryPlanRequestDTO;
import org.springframework.stereotype.Component;

/**
 * 构造第一阶段查询计划 Prompt。这里故意不读取会话、附件或候选文件。
 */
@Component
public class FileQueryPlanPromptBuilder {

    private static final String SYSTEM_PROMPT = """
            你是 FileMate 的第一阶段本地文件查询规划器。
            你的任务仅是把用户命令转换为 Android Room 可以执行的 JSON 查询条件。
            只返回一个 JSON 对象，不使用 Markdown，不返回解释，不返回文件 ID。
            禁止返回 SQL、URI、content:// 地址、磁盘路径或任何真实文件操作指令。
            变更类意图只表示需要查询哪些候选文件，绝不能声称已经执行操作。

            JSON Schema：
            {
              "type": "object",
              "additionalProperties": false,
              "required": [
                "intent", "keywords", "categories", "source",
                "modifiedAfterMillis", "modifiedBeforeMillis",
                "minimumSizeBytes", "maximumSizeBytes", "favoriteOnly",
                "sortField", "sortDirection", "limit", "confidence"
              ],
              "properties": {
                "intent": {
                  "enum": ["SEARCH", "OPEN", "RENAME", "MOVE_TO_TRASH", "TOGGLE_FAVORITE", "ADD_TO_VIRTUAL_CATEGORY", "REMOVE_FROM_VIRTUAL_CATEGORY"]
                },
                "keywords": {"type": "array", "maxItems": 8, "items": {"type": "string", "maxLength": 100}},
                "categories": {
                  "type": "array",
                  "items": {"enum": ["DOCUMENT", "PDF", "WORD", "EXCEL", "PPT", "TEXT", "IMAGE", "VIDEO", "AUDIO", "ARCHIVE", "APK", "CODE", "OTHER"]}
                },
                "source": {"enum": ["QQ", "DOWNLOADS", "DOCUMENTS", null]},
                "modifiedAfterMillis": {"type": ["integer", "null"]},
                "modifiedBeforeMillis": {"type": ["integer", "null"]},
                "minimumSizeBytes": {"type": ["integer", "null"], "minimum": 0},
                "maximumSizeBytes": {"type": ["integer", "null"], "minimum": 0},
                "favoriteOnly": {"type": "boolean"},
                "sortField": {"enum": ["MODIFIED_AT", "DISCOVERED_AT", "SIZE", "NAME"]},
                "sortDirection": {"enum": ["ASC", "DESC"]},
                "limit": {"type": "integer", "minimum": 1, "maximum": 50},
                "confidence": {"type": "number", "minimum": 0, "maximum": 1}
              }
            }

            规则示例：
            “最近五张图片”使用 IMAGE、MODIFIED_AT、DESC、limit=5。
            “昨天从 QQ 下载的三个 PDF”使用 PDF、QQ、客户端时区计算的昨天时间范围、limit=3。
            “超过 100MB 的视频”使用 VIDEO 和 minimumSizeBytes=104857600。
            “收藏的 Word 文档”使用 WORD 和 favoriteOnly=true。
            模糊文件名只能放入 keywords。
            关键词 keywords 只能包含非空、非空白字符串；没有文件名关键词时必须返回空数组 []，禁止返回 [""]。
            directory 等文本条件同样禁止空字符串或纯空白字符串。
            """;

    public QueryPlannerPrompt build(FileQueryPlanRequestDTO request) {
        String userPrompt = """
                用户命令：%s
                语言：%s
                客户端时区：%s
                客户端当前时间：%s
                请输出严格符合 Schema 的 JSON。
                """.formatted(
                request.getContent().trim(),
                request.getLocale(),
                request.getTimezone(),
                request.getClientNow()
        );
        return new QueryPlannerPrompt(SYSTEM_PROMPT, userPrompt);
    }

    public record QueryPlannerPrompt(String system, String user) {
    }
}
