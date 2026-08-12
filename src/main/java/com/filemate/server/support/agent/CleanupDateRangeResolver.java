package com.filemate.server.support.agent;

import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.dto.CleanupIntentDTO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import org.springframework.stereotype.Component;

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
 * 将 CLEANUP 请求中的相对日期转换为客户端时区的自然日范围。
 *
 * <p>返回的范围是左闭右开区间 [fromMillis, toExclusiveMillis)。对“最近 N 天”
 * 这类语义，服务端优先使用用户请求和 clientNow 重新计算，不信任模型生成的
 * 相对时间戳。</p>
 */
@Component
public class CleanupDateRangeResolver {

    public static final String DEFAULT_TIMEZONE = "Asia/Shanghai";

    private static final Pattern RECENT_DAYS_PATTERN = Pattern.compile(
            "(?:最近|近)\\s*([0-9]{1,2}|[一二两三四五六七八九十百]+)\\s*天");
    private static final Map<Character, Integer> CHINESE_DIGITS = Map.ofEntries(
            Map.entry('一', 1), Map.entry('二', 2), Map.entry('两', 2),
            Map.entry('三', 3), Map.entry('四', 4), Map.entry('五', 5),
            Map.entry('六', 6), Map.entry('七', 7), Map.entry('八', 8),
            Map.entry('九', 9), Map.entry('十', 10)
    );

    public DateRange resolve(CleanupIntentDTO intent, AgentChatRequestDTO request) {
        if (intent == null) {
            throw invalid("清理建议筛选参数不能为空");
        }
        ZoneId zoneId = resolveZone(request == null ? null : request.getTimezone());
        Instant now = resolveNow(request == null ? null : request.getClientNow(), zoneId);
        LocalDate today = now.atZone(zoneId).toLocalDate();
        String question = request == null || request.getQuestion() == null
                ? "" : request.getQuestion().replaceAll("\\s+", "");

        if (question.contains("昨天")) {
            return apply(intent, naturalDay(today.minusDays(1), zoneId));
        }
        if (question.contains("今天")) {
            return apply(intent, naturalDay(today, zoneId));
        }

        Matcher matcher = RECENT_DAYS_PATTERN.matcher(question);
        if (matcher.find()) {
            int days = parseDays(matcher.group(1));
            if (days < 1 || days > 366) {
                throw invalid("最近天数必须在 1 到 366 之间");
            }
            DateRange range = new DateRange(
                    startOfDay(today.minusDays(days - 1), zoneId),
                    startOfDay(today.plusDays(1), zoneId)
            );
            return apply(intent, range);
        }

        return new DateRange(intent.getDateFrom(), intent.getDateTo());
    }

    private DateRange apply(CleanupIntentDTO intent, DateRange range) {
        intent.setDateFrom(range.fromMillis());
        intent.setDateTo(range.toExclusiveMillis());
        return range;
    }

    private DateRange naturalDay(LocalDate date, ZoneId zoneId) {
        return new DateRange(
                startOfDay(date, zoneId),
                startOfDay(date.plusDays(1), zoneId)
        );
    }

    private long startOfDay(LocalDate date, ZoneId zoneId) {
        return date.atStartOfDay(zoneId).toInstant().toEpochMilli();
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
        if ("十".equals(value)) return 10;
        if (value.startsWith("十")) {
            return 10 + CHINESE_DIGITS.getOrDefault(value.charAt(1), 0);
        }
        if (value.endsWith("十")) {
            return CHINESE_DIGITS.getOrDefault(value.charAt(0), 0) * 10;
        }
        if (value.length() == 2 && value.charAt(1) == '十') {
            return CHINESE_DIGITS.getOrDefault(value.charAt(0), 0) * 10;
        }
        throw invalid("无法识别最近天数");
    }

    private BusinessException invalid(String message) {
        return new BusinessException(ApiErrorCode.FILE_QUERY_PLAN_INVALID, message);
    }

    public record DateRange(Long fromMillis, Long toExclusiveMillis) {
    }
}
