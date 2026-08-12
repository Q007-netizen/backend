package com.filemate.server.support.attachment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 将 Tika 清洗后的正文切分为可持久化、可控制上下文长度的文本块。
 */
@Component
public class AttachmentTextChunker {

    private final int chunkSize;
    private final int overlap;

    public AttachmentTextChunker(
            @Value("${filemate.attachment.chunk-size:4000}") int chunkSize,
            @Value("${filemate.attachment.chunk-overlap:400}") int overlap
    ) {
        if (chunkSize < 500) {
            throw new IllegalArgumentException("Attachment chunk size must be at least 500");
        }
        if (overlap < 0 || overlap >= chunkSize) {
            throw new IllegalArgumentException(
                    "Attachment chunk overlap must be between 0 and chunkSize - 1");
        }
        this.chunkSize = chunkSize;
        this.overlap = overlap;
    }

    public List<TextChunk> split(String text) {
        if (text == null || text.isBlank()) {
            return Collections.emptyList();
        }

        List<TextChunk> chunks = new ArrayList<>();
        int cursor = 0;
        while (cursor < text.length()) {
            int hardEnd = Math.min(cursor + chunkSize, text.length());
            int boundary = hardEnd == text.length()
                    ? hardEnd
                    : findPreferredBoundary(text, cursor, hardEnd);
            boundary = avoidSplittingSurrogatePair(text, boundary);

            int contentStart = skipLeadingWhitespace(text, cursor, boundary);
            int contentEnd = trimTrailingWhitespace(text, contentStart, boundary);
            if (contentStart < contentEnd) {
                chunks.add(new TextChunk(
                        chunks.size(),
                        contentStart,
                        contentEnd,
                        text.substring(contentStart, contentEnd)
                ));
            }

            if (boundary >= text.length()) {
                break;
            }

            // 重叠保留上一段末尾语义；若重叠区全是空白，则直接从边界继续。
            int nextCursor = Math.max(boundary - overlap, cursor + 1);
            nextCursor = skipLeadingWhitespace(text, nextCursor, boundary);
            cursor = nextCursor >= boundary ? boundary : nextCursor;
        }
        return chunks;
    }

    private int findPreferredBoundary(String text, int start, int hardEnd) {
        // 只在目标长度后 25% 内寻找自然边界，避免为了换行产生过短分段。
        int minimumBoundary = start + (chunkSize * 3 / 4);

        int paragraph = text.lastIndexOf("\n\n", hardEnd - 1);
        if (paragraph >= minimumBoundary) {
            return paragraph + 2;
        }

        int line = text.lastIndexOf('\n', hardEnd - 1);
        if (line >= minimumBoundary) {
            return line + 1;
        }

        int whitespace = text.lastIndexOf(' ', hardEnd - 1);
        if (whitespace >= minimumBoundary) {
            return whitespace + 1;
        }
        return hardEnd;
    }

    private static int avoidSplittingSurrogatePair(String text, int boundary) {
        if (boundary > 0 && boundary < text.length()
                && Character.isHighSurrogate(text.charAt(boundary - 1))
                && Character.isLowSurrogate(text.charAt(boundary))) {
            return boundary - 1;
        }
        return boundary;
    }

    private static int skipLeadingWhitespace(String text, int start, int end) {
        int result = start;
        while (result < end && Character.isWhitespace(text.charAt(result))) {
            result++;
        }
        return result;
    }

    private static int trimTrailingWhitespace(String text, int start, int end) {
        int result = end;
        while (result > start && Character.isWhitespace(text.charAt(result - 1))) {
            result--;
        }
        return result;
    }

    /**
     * charEnd 为不包含端点，满足 content == source.substring(charStart, charEnd)。
     */
    public record TextChunk(int index, int charStart, int charEnd, String content) {
    }
}
