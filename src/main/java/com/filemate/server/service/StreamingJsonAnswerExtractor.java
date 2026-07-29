package com.filemate.server.service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从模型分块返回的 JSON 中增量提取 {@code answer} 字符串。
 *
 * <p>完整原始 JSON 仍由业务服务缓存并在流结束后交给 Jackson 严格校验；
 * 本类只负责把可展示的回答字符解码后尽快发送给客户端，避免暴露计划 JSON 外壳。</p>
 */
public final class StreamingJsonAnswerExtractor {

    private static final Pattern ANSWER_START =
            Pattern.compile("\"answer\"\\s*:\\s*\"");

    private final StringBuilder searchBuffer = new StringBuilder();
    private final StringBuilder extractedAnswer = new StringBuilder();

    private boolean readingAnswer;
    private boolean finished;
    private boolean escaped;
    private int unicodeDigitsRemaining;
    private int unicodeValue;

    /**
     * 接收一个模型原始分块，返回本次新解码出的回答文本。
     */
    public String accept(String chunk) {
        if (chunk == null || chunk.isEmpty() || finished) {
            return "";
        }

        if (!readingAnswer) {
            searchBuffer.append(chunk);
            Matcher matcher = ANSWER_START.matcher(searchBuffer);
            if (!matcher.find()) {
                return "";
            }
            readingAnswer = true;
            String remainder = searchBuffer.substring(matcher.end());
            searchBuffer.setLength(0);
            return decodeAnswerCharacters(remainder);
        }
        return decodeAnswerCharacters(chunk);
    }

    public String getExtractedAnswer() {
        return extractedAnswer.toString();
    }

    public boolean isFinished() {
        return finished;
    }

    private String decodeAnswerCharacters(String value) {
        StringBuilder delta = new StringBuilder();
        for (int index = 0; index < value.length() && !finished; index++) {
            char current = value.charAt(index);

            if (unicodeDigitsRemaining > 0) {
                int hex = Character.digit(current, 16);
                if (hex < 0) {
                    // 完整 JSON 最终会由 Jackson 报错；流阶段不猜测损坏的转义内容。
                    unicodeDigitsRemaining = 0;
                    unicodeValue = 0;
                    continue;
                }
                unicodeValue = (unicodeValue << 4) | hex;
                unicodeDigitsRemaining--;
                if (unicodeDigitsRemaining == 0) {
                    appendDecoded((char) unicodeValue, delta);
                    unicodeValue = 0;
                }
                continue;
            }

            if (escaped) {
                escaped = false;
                switch (current) {
                    case '"' -> appendDecoded('"', delta);
                    case '\\' -> appendDecoded('\\', delta);
                    case '/' -> appendDecoded('/', delta);
                    case 'b' -> appendDecoded('\b', delta);
                    case 'f' -> appendDecoded('\f', delta);
                    case 'n' -> appendDecoded('\n', delta);
                    case 'r' -> appendDecoded('\r', delta);
                    case 't' -> appendDecoded('\t', delta);
                    case 'u' -> unicodeDigitsRemaining = 4;
                    default -> {
                        // 非法转义留给最终的完整 JSON 校验处理。
                    }
                }
                continue;
            }

            if (current == '\\') {
                escaped = true;
            } else if (current == '"') {
                finished = true;
            } else {
                appendDecoded(current, delta);
            }
        }
        return delta.toString();
    }

    private void appendDecoded(char value, StringBuilder delta) {
        delta.append(value);
        extractedAnswer.append(value);
    }
}
