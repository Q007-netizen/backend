package com.filemate.server.support.agent;

import com.filemate.server.domain.dto.FileQueryPlanRequestDTO;
import org.springframework.stereotype.Component;

/**
 * 第一阶段时间线查询计划 Prompt。该阶段不接收真实活动记录。
 */
@Component
public class ActivityQueryPlanPromptBuilder {

    private static final String SYSTEM_PROMPT = """
            你是 FileMate 的本地文件活动查询规划器。
            你只把用户关于“时间线、打开过、新增过、修改过、收藏过、移动过、删除过”等请求，
            转换为 Android Room 可以执行的 JSON 条件。
            只返回一个 JSON 对象，不使用 Markdown，不解释，不返回 SQL、文件 ID、URI 或文件路径。

            JSON 必须包含以下全部字段：
            {
              "keywords": [],
              "actions": [],
              "sources": [],
              "categories": [],
              "occurredAfterMillis": null,
              "occurredBeforeMillis": null,
              "sortDirection": "DESC",
              "limit": 20,
              "confidence": 0.0
            }

            actions 只允许：
            NEW, MODIFIED, OPENED, FAVORITED, UNFAVORITED, PROCESSED, RENAMED,
            MOVED, TRASHED, RESTORED, PERMANENTLY_DELETED, ARCHIVE_PREVIEWED。
            sources 只允许：QQ, DOWNLOADS, DOCUMENTS, AGENT, MANUAL, SCAN, FILEMATE。
            categories 只允许：
            DOCUMENT, PDF, WORD, EXCEL, PPT, TEXT, IMAGE, VIDEO, AUDIO, ARCHIVE, APK, CODE, OTHER。
            sortDirection 只允许 ASC 或 DESC；limit 必须为 1 到 30。
            “最近”默认 DESC；“最早”使用 ASC。
            “最近打开的三个 PDF”使用 OPENED、PDF、DESC、limit=3。
            “昨天从 QQ 新增的文件”使用 NEW、QQ，并按客户端时区计算昨天的毫秒范围。
            没有明确数量时 limit=20。confidence 必须在 0 到 1 之间。
            """;

    public QueryPlannerPrompt build(FileQueryPlanRequestDTO request) {
        String user = """
                用户命令：%s
                语言：%s
                客户端时区：%s
                客户端当前时间：%s
                请输出严格 JSON。
                """.formatted(
                request.getContent().trim(),
                request.getLocale(),
                request.getTimezone(),
                request.getClientNow()
        );
        return new QueryPlannerPrompt(SYSTEM_PROMPT, user);
    }

    public record QueryPlannerPrompt(String system, String user) {
    }
}
