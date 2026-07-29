package com.filemate.server.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StreamingJsonAnswerExtractorTest {

    @Test
    void extractsOnlyAnswerAcrossArbitraryChunks() {
        StreamingJsonAnswerExtractor extractor = new StreamingJsonAnswerExtractor();

        assertEquals("", extractor.accept("```json\n{\"ans"));
        assertEquals("附件", extractor.accept("wer\":\"附件"));
        assertEquals("内容", extractor.accept("内容\",\"plan\":{\"summary\":\"不能发送\""));
        assertTrue(extractor.isFinished());
        assertEquals("附件内容", extractor.getExtractedAnswer());
    }

    @Test
    void decodesEscapesSplitAcrossChunks() {
        StreamingJsonAnswerExtractor extractor = new StreamingJsonAnswerExtractor();

        assertEquals("第一行\n", extractor.accept("{\"answer\":\"第一行\\n"));
        assertEquals("中", extractor.accept("\\u4e2d\\u"));
        assertEquals("文和\"引号\"", extractor.accept("6587和\\\"引号\\\"\",\"plan\":null}"));
        assertEquals("第一行\n中文和\"引号\"", extractor.getExtractedAnswer());
    }

    @Test
    void ignoresPlainTextSoServiceCanUseFinalFallback() {
        StreamingJsonAnswerExtractor extractor = new StreamingJsonAnswerExtractor();

        assertEquals("", extractor.accept("这是普通文本回答"));
        assertFalse(extractor.isFinished());
        assertEquals("", extractor.getExtractedAnswer());
    }
}
