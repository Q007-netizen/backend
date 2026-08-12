package com.filemate.server.support.agent;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertTrue;

class FileAgentPromptContractTest {

    @Test
    void findPromptDefinesRecentImageCountAndAllSortSemantics() throws IOException {
        String prompt = resource("txt/find-agent-system-message.txt");
        assertTrue(prompt.contains("查找最近的三张图片"));
        assertTrue(prompt.contains("\"sortField\":\"MODIFIED_AT\""));
        assertTrue(prompt.contains("\"sortDirection\":\"DESC\""));
        assertTrue(prompt.contains("\"limit\":3"));
        assertTrue(prompt.contains("DISCOVERED_AT"));
        assertTrue(prompt.contains("SIZE"));
        assertTrue(prompt.contains("NAME"));
    }

    @Test
    void everyMutationPromptDefinesBoundedTopMatches() throws IOException {
        for (String name : new String[]{
                "delete-file", "move", "favorite", "category"
        }) {
            String prompt = resource("txt/" + name + "-agent-system-message.txt");
            assertTrue(prompt.contains("TOP_MATCHES"), name);
            assertTrue(prompt.contains("limit"), name);
            assertTrue(prompt.contains("sortField"), name);
        }
    }

    @Test
    void deletePromptDefinesNewFileTimeBasisAndStrictTenKbExample() throws IOException {
        String prompt = resource("txt/delete-file-agent-system-message.txt");
        assertTrue(prompt.contains("帮我删除今天新增的小于10kb的文件"));
        assertTrue(prompt.contains("\"timeField\":\"DISCOVERED_AT\""));
        assertTrue(prompt.contains("\"sizeMax\":10239"));
        assertTrue(prompt.contains("1KB=1024"));
    }

    private String resource(String path) throws IOException {
        try (var stream = getClass().getClassLoader().getResourceAsStream(path)) {
            if (stream == null) {
                throw new IOException("Missing test resource: " + path);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
