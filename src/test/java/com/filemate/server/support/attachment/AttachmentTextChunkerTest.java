package com.filemate.server.support.attachment;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AttachmentTextChunkerTest {

    @Test
    void returnsNoChunksForBlankText() {
        AttachmentTextChunker chunker = new AttachmentTextChunker(1000, 100);

        assertTrue(chunker.split(null).isEmpty());
        assertTrue(chunker.split(" \n\t ").isEmpty());
    }

    @Test
    void keepsShortTextInOneExactChunk() {
        AttachmentTextChunker chunker = new AttachmentTextChunker(1000, 100);
        String source = "第一段正文\n第二行";

        List<AttachmentTextChunker.TextChunk> chunks = chunker.split(source);

        assertEquals(1, chunks.size());
        assertEquals(0, chunks.get(0).index());
        assertEquals(source, chunks.get(0).content());
        assertEquals(source.substring(
                chunks.get(0).charStart(), chunks.get(0).charEnd()),
                chunks.get(0).content());
    }

    @Test
    void prefersNaturalBoundariesAndRetainsOverlap() {
        AttachmentTextChunker chunker = new AttachmentTextChunker(1000, 120);
        String source = ("alpha beta gamma ".repeat(45) + "\n\n").repeat(4);

        List<AttachmentTextChunker.TextChunk> chunks = chunker.split(source);

        assertTrue(chunks.size() >= 4);
        for (int index = 0; index < chunks.size(); index++) {
            AttachmentTextChunker.TextChunk chunk = chunks.get(index);
            assertEquals(index, chunk.index());
            assertTrue(chunk.content().length() <= 1000);
            assertEquals(source.substring(chunk.charStart(), chunk.charEnd()),
                    chunk.content());
            if (index > 0) {
                assertTrue(chunk.charStart() < chunks.get(index - 1).charEnd(),
                        "相邻分段应保留上下文重叠");
            }
        }
    }

    @Test
    void neverSplitsUtf16SurrogatePair() {
        AttachmentTextChunker chunker = new AttachmentTextChunker(1000, 0);
        String source = "a".repeat(999) + "😀" + "b".repeat(100);

        List<AttachmentTextChunker.TextChunk> chunks = chunker.split(source);

        assertEquals(2, chunks.size());
        assertFalse(Character.isHighSurrogate(
                chunks.get(0).content().charAt(chunks.get(0).content().length() - 1)));
        assertTrue(chunks.get(1).content().startsWith("😀"));
    }

    @Test
    void rejectsUnsafeChunkConfiguration() {
        assertThrows(IllegalArgumentException.class,
                () -> new AttachmentTextChunker(499, 10));
        assertThrows(IllegalArgumentException.class,
                () -> new AttachmentTextChunker(1000, 1000));
    }
}
