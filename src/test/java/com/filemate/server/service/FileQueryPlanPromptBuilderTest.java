package com.filemate.server.service;

import com.filemate.server.domain.dto.FileQueryPlanRequestDTO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileQueryPlanPromptBuilderTest {

    @Test
    void includesOnlyFirstStageContextAndSafetySchema() {
        FileQueryPlanRequestDTO request = new FileQueryPlanRequestDTO();
        request.setContent("昨天从 QQ 下载的三个 PDF");
        request.setLocale("zh-CN");
        request.setTimezone("Asia/Shanghai");
        request.setClientNow("2026-07-28T16:10:00+08:00");

        FileQueryPlanPromptBuilder.QueryPlannerPrompt prompt =
                new FileQueryPlanPromptBuilder().build(request);

        assertTrue(prompt.system().contains("禁止返回 SQL"));
        assertTrue(prompt.system().contains("\"maximumSizeBytes\""));
        assertTrue(prompt.user().contains("昨天从 QQ 下载的三个 PDF"));
        assertTrue(prompt.user().contains("Asia/Shanghai"));
        assertFalse(prompt.user().contains("候选文件"));
        assertFalse(prompt.user().contains("附件"));
        assertFalse(prompt.user().contains("API Key"));
    }
}
