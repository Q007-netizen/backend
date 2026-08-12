package com.filemate.server.support.agent;

import com.filemate.server.domain.dto.CleanupAnalysisDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CLEANUP 元数据分析的宽容解析器。
 *
 * <p>优先解析 JSON；JSON 不完整、被 Markdown 包裹或模型直接返回自然语言时，
 * 仍保留可展示的总结。推荐文件序号属于可选信息，解析失败不会丢弃回答。</p>
 */
@Component
@RequiredArgsConstructor
public class CleanupAnalysisOutputParser {

    private static final int MAX_SUMMARY_LENGTH = 4_000;
    private static final int MAX_INDEXES = 30;
    private static final Pattern INDEX_MARKER = Pattern.compile(
            "(?is)<!--\\s*CLEANUP_INDEXES\\s*:\\s*([0-9,，\\s]+)\\s*-->");
    private static final Pattern JSON_INDEXES = Pattern.compile(
            "(?is)[\"']?(?:possibleCleanupIndexes|recommendedIndexes|cleanupIndexes)[\"']?"
                    + "\\s*:\\s*\\[([^]]*)]");
    private static final Pattern INTEGER = Pattern.compile("\\d+");

    private final ObjectMapper objectMapper;

    public ParsedAnalysis parse(String rawOutput) {
        if (rawOutput == null || rawOutput.isBlank()) {
            return new ParsedAnalysis(null, List.of());
        }
        String raw = rawOutput.trim();
        ParsedAnalysis json = parseJson(raw);
        if (json != null && json.summary() != null) {
            return json;
        }

        List<Integer> indexes = extractIndexes(raw);
        String summary = INDEX_MARKER.matcher(raw).replaceAll("").trim();
        summary = stripFence(summary);
        if (looksLikeJsonObject(summary)) {
            String extracted = extractJsonString(summary, "summary");
            if (extracted != null) summary = extracted;
        }
        return new ParsedAnalysis(normalizeSummary(summary), indexes);
    }

    private ParsedAnalysis parseJson(String raw) {
        String candidate = extractJsonObject(stripFence(raw));
        if (candidate == null) return null;
        try {
            CleanupAnalysisDTO dto = objectMapper.readerFor(CleanupAnalysisDTO.class)
                    .without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .readValue(candidate);
            return new ParsedAnalysis(
                    normalizeSummary(dto.getSummary()),
                    normalizeIndexes(dto.getPossibleCleanupIndexes()));
        } catch (Exception ignored) {
            return null;
        }
    }

    private List<Integer> extractIndexes(String raw) {
        Matcher marker = INDEX_MARKER.matcher(raw);
        if (marker.find()) return parseIntegers(marker.group(1));
        Matcher json = JSON_INDEXES.matcher(raw);
        return json.find() ? parseIntegers(json.group(1)) : List.of();
    }

    private List<Integer> parseIntegers(String raw) {
        LinkedHashSet<Integer> indexes = new LinkedHashSet<>();
        Matcher matcher = INTEGER.matcher(raw == null ? "" : raw);
        while (matcher.find() && indexes.size() < MAX_INDEXES) {
            try {
                int value = Integer.parseInt(matcher.group());
                if (value > 0) indexes.add(value);
            } catch (NumberFormatException ignored) {
                // Ignore an out-of-range model value; remaining indexes are still usable.
            }
        }
        return List.copyOf(indexes);
    }

    private List<Integer> normalizeIndexes(List<Integer> raw) {
        if (raw == null) return List.of();
        LinkedHashSet<Integer> unique = new LinkedHashSet<>();
        for (Integer value : raw) {
            if (value != null && value > 0) unique.add(value);
            if (unique.size() >= MAX_INDEXES) break;
        }
        return new ArrayList<>(unique);
    }

    private String stripFence(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (!value.startsWith("```")) return value;
        int firstLineEnd = value.indexOf('\n');
        int closing = value.lastIndexOf("```");
        if (firstLineEnd > 0 && closing > firstLineEnd) {
            return value.substring(firstLineEnd + 1, closing).trim();
        }
        return value;
    }

    private String extractJsonObject(String value) {
        if (value == null) return null;
        int start = value.indexOf('{');
        int end = value.lastIndexOf('}');
        return start >= 0 && end > start ? value.substring(start, end + 1) : null;
    }

    private boolean looksLikeJsonObject(String value) {
        return value != null && value.trim().startsWith("{") && value.trim().endsWith("}");
    }

    private String extractJsonString(String value, String field) {
        try {
            var node = objectMapper.readTree(value);
            var summary = node.get(field);
            return summary == null || !summary.isTextual() ? null : summary.asText();
        } catch (Exception ignored) {
            return null;
        }
    }

    private String normalizeSummary(String value) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.trim();
        return normalized.substring(0, Math.min(normalized.length(), MAX_SUMMARY_LENGTH));
    }

    public record ParsedAnalysis(String summary, List<Integer> indexes) {
    }
}
