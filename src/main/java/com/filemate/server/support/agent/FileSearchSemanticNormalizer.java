package com.filemate.server.support.agent;

import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.dto.FileSearchParams;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.FileQueryTimeField;
import com.filemate.server.exception.BusinessException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.zone.ZoneRulesException;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 用服务端规则归一化文件查询中的相对日期和常见大小表达。
 *
 * <p>模型仍负责提取一般筛选条件；“今天/昨天”等边界必须根据客户端时区
 * 重新计算。“小于 N KB”会转换成整数文件大小可表达的最大值 N*1024-1，
 * 从而保留严格小于语义。</p>
 */
@Component
public class FileSearchSemanticNormalizer {

    public static final String DEFAULT_TIMEZONE = "Asia/Shanghai";

    private static final Pattern RECENT_DAYS_PATTERN = Pattern.compile(
            "(?:最近|近)\\s*([0-9]{1,2}|[一二两三四五六七八九十百]+)\\s*天");
    private static final Pattern MAX_EXCLUSIVE_PATTERN = sizePattern(
            "小于|少于|低于|不足|未满");
    private static final Pattern MAX_INCLUSIVE_PATTERN = sizePattern(
            "不超过|不大于|至多|最多|小于等于");
    private static final Pattern MIN_EXCLUSIVE_PATTERN = sizePattern(
            "大于|多于|高于|超过");
    private static final Pattern MIN_INCLUSIVE_PATTERN = sizePattern(
            "不少于|不低于|至少|大于等于");

    private static final Map<Character, Integer> CHINESE_DIGITS = Map.ofEntries(
            Map.entry('一', 1), Map.entry('二', 2), Map.entry('两', 2),
            Map.entry('三', 3), Map.entry('四', 4), Map.entry('五', 5),
            Map.entry('六', 6), Map.entry('七', 7), Map.entry('八', 8),
            Map.entry('九', 9), Map.entry('十', 10)
    );

    public void normalize(FileSearchParams params, AgentChatRequestDTO request) {
        if (params == null) {
            throw invalid("文件筛选参数不能为空");
        }
        String question = request == null || request.getQuestion() == null
                ? "" : request.getQuestion();
        String compactQuestion = question.replaceAll("\\s+", "");

        if (containsDiscoveryCue(compactQuestion)) {
            params.setTimeField(FileQueryTimeField.DISCOVERED_AT);
        } else if (params.getTimeField() == null) {
            params.setTimeField(FileQueryTimeField.MODIFIED_AT);
        }

        normalizeRelativeDate(params, request, compactQuestion);
        normalizeSize(params, question);
    }

    private void normalizeRelativeDate(
            FileSearchParams params,
            AgentChatRequestDTO request,
            String question
    ) {
        ZoneId zoneId = resolveZone(request == null ? null : request.getTimezone());
        LocalDate today = resolveNow(
                request == null ? null : request.getClientNow(), zoneId)
                .atZone(zoneId).toLocalDate();
        if (question.contains("今天")) {
            setDateRange(params, today, today);
            return;
        }
        if (question.contains("昨天")) {
            setDateRange(params, today.minusDays(1), today.minusDays(1));
            return;
        }
        Matcher matcher = RECENT_DAYS_PATTERN.matcher(question);
        if (matcher.find()) {
            int days = parseDays(matcher.group(1));
            if (days < 1 || days > 366) {
                throw invalid("最近天数必须在 1 到 366 之间");
            }
            setDateRange(params, today.minusDays(days - 1L), today);
        }
    }

    private void normalizeSize(FileSearchParams params, String question) {
        Matcher maxInclusive = MAX_INCLUSIVE_PATTERN.matcher(question);
        if (maxInclusive.find()) {
            params.setSizeMax(toBytes(maxInclusive));
        } else {
            Matcher maxExclusive = MAX_EXCLUSIVE_PATTERN.matcher(question);
            if (maxExclusive.find()) {
                long boundary = toBytes(maxExclusive);
                if (boundary <= 0) {
                    throw invalid("文件大小上限必须大于 0");
                }
                params.setSizeMax(boundary - 1L);
            }
        }

        Matcher minInclusive = MIN_INCLUSIVE_PATTERN.matcher(question);
        if (minInclusive.find()) {
            params.setSizeMin(toBytes(minInclusive));
        } else {
            Matcher minExclusive = MIN_EXCLUSIVE_PATTERN.matcher(question);
            if (minExclusive.find()) {
                params.setSizeMin(Math.addExact(toBytes(minExclusive), 1L));
            }
        }
    }

    private long toBytes(Matcher matcher) {
        try {
            BigDecimal value = new BigDecimal(matcher.group(1));
            BigDecimal multiplier = switch (matcher.group(2).toLowerCase()) {
                case "b" -> BigDecimal.ONE;
                case "k", "kb", "kib" -> BigDecimal.valueOf(1024L);
                case "m", "mb", "mib" -> BigDecimal.valueOf(1024L * 1024L);
                case "g", "gb", "gib" -> BigDecimal.valueOf(1024L * 1024L * 1024L);
                default -> throw invalid("无法识别文件大小单位");
            };
            return value.multiply(multiplier)
                    .setScale(0, RoundingMode.FLOOR)
                    .longValueExact();
        } catch (ArithmeticException | NumberFormatException exception) {
            throw invalid("文件大小超出支持范围");
        }
    }

    private boolean containsDiscoveryCue(String question) {
        return question.contains("新增")
                || question.contains("新添加")
                || question.contains("刚添加")
                || question.contains("刚发现")
                || question.contains("刚同步")
                || question.contains("刚下载")
                || question.contains("今天下载")
                || question.contains("昨天下载")
                || question.contains("最近下载");
    }

    private void setDateRange(FileSearchParams params, LocalDate from, LocalDate to) {
        params.setDateFrom(from.toString());
        params.setDateTo(to.toString());
    }

    private ZoneId resolveZone(String timezone) {
        String value = timezone == null || timezone.isBlank()
                ? DEFAULT_TIMEZONE : timezone.trim();
        try {
            return ZoneId.of(value);
        } catch (ZoneRulesException exception) {
            throw invalid("timezone 必须是有效的 IANA 时区");
        }
    }

    private Instant resolveNow(String clientNow, ZoneId zoneId) {
        if (clientNow == null || clientNow.isBlank()) {
            return Instant.now();
        }
        String value = clientNow.trim();
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException ignored) {
            try {
                return Instant.parse(value);
            } catch (DateTimeParseException ignoredAgain) {
                try {
                    return LocalDateTime.parse(value).atZone(zoneId).toInstant();
                } catch (DateTimeParseException exception) {
                    throw invalid("clientNow 必须是有效的 ISO-8601 时间");
                }
            }
        }
    }

    private int parseDays(String value) {
        if (value.chars().allMatch(Character::isDigit)) {
            return Integer.parseInt(value);
        }
        if (value.length() == 1) {
            Integer digit = CHINESE_DIGITS.get(value.charAt(0));
            if (digit != null) return digit;
        }
        if (value.startsWith("十")) {
            return 10 + (value.length() == 1
                    ? 0 : CHINESE_DIGITS.getOrDefault(value.charAt(1), 0));
        }
        if (value.endsWith("十")) {
            return CHINESE_DIGITS.getOrDefault(value.charAt(0), 0) * 10;
        }
        throw invalid("无法识别最近天数");
    }

    private static Pattern sizePattern(String comparator) {
        return Pattern.compile(
                "(?:" + comparator + ")\\s*([0-9]+(?:\\.[0-9]+)?)\\s*"
                        + "(kib|mib|gib|kb|mb|gb|k|m|g|b)(?=$|[^a-z0-9])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
        );
    }

    private BusinessException invalid(String message) {
        return new BusinessException(ApiErrorCode.FILE_QUERY_PLAN_INVALID, message);
    }
}
