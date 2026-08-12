package com.filemate.server.support.agent;

import com.filemate.server.config.CleanupProperties;
import com.filemate.server.domain.po.FmCloudFileIndex;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.UUID;
import java.time.Duration;
import java.time.Instant;

/**
 * 基于可信文件索引生成确定性的清理建议。
 *
 * <p>大模型不参与规则判断。引擎只返回建议，不创建删除计划或修改文件索引。</p>
 */
@Component
@RequiredArgsConstructor
public class CleanupSuggestionRuleEngine {

    private static final Pattern SHA256_PATTERN = Pattern.compile("(?i)[0-9a-f]{64}");
    private static final Set<String> TEMPORARY_EXTENSIONS = Set.of(
            "tmp", "temp", "part", "crdownload", "download");
    private static final Set<String> INSTALLER_EXTENSIONS = Set.of("apk", "apks", "xapk");
    private static final Set<String> ARCHIVE_EXTENSIONS = Set.of("zip", "rar", "7z", "tar", "gz");
    private static final Set<String> CONFIG_EXTENSIONS = Set.of(
            "ini", "conf", "config", "properties", "yaml", "yml", "xml", "nomedia");
    private static final Set<String> SYNC_STATES = Set.of(
            "downloading", "syncing", "in_progress", "pending");
    private static final Set<String> SUSPICIOUS_NAME_MARKERS = Set.of(
            "temp", "tmp", "cache", "缓存", "临时", "副本", "copy", "复制");
    private static final Set<String> CACHE_LOCATION_MARKERS = Set.of(
            "cache", "缓存", "temp", "tmp", "temporary");
    private static final Set<String> BROWSER_LOCATION_MARKERS = Set.of(
            "browser", "浏览器", "webview", "chromium", "chrome", "firefox",
            "code_cache", "http_cache", "serviceworker");
    private static final Set<String> USER_FILE_LOCATION_MARKERS = Set.of(
            "download", "pictures", "photos", "documents", "dcim", "music", "video");
    private static final Pattern HTTP_NAME_PATTERN = Pattern.compile(
            "(?i)^(?:https?://|https?%3a|https?[-_])");
    private static final long TINY_FILE_BYTES = 1024L;
    private static final long STALE_TEMPORARY_DAYS = 30L;

    private final CleanupProperties cleanupProperties;

    public List<CleanupSuggestion> suggest(List<FmCloudFileIndex> candidates) {
        return suggest(candidates, Set.of());
    }

    /**
     * @param candidates 已由 CleanupCandidateService 校验归属和文件存在状态的候选
     * @param protectedIdentities 当前未完成计划中的文件身份；这些文件不会被建议
     */
    public List<CleanupSuggestion> suggest(
            List<FmCloudFileIndex> candidates,
            Set<FileIdentity> protectedIdentities
    ) {
        if (candidates == null || candidates.isEmpty()) return List.of();
        Set<FileIdentity> protectedSet = protectedIdentities == null
                ? Set.of() : new HashSet<>(protectedIdentities);
        Map<FileIdentity, CleanupSuggestion> suggestions = new LinkedHashMap<>();

        addDuplicateSuggestions(candidates, protectedSet, suggestions);
        for (FmCloudFileIndex file : candidates) {
            if (!isExecutableCandidate(file) || isProtected(file, protectedSet)) continue;
            String extension = extension(file);
            if (TEMPORARY_EXTENSIONS.contains(extension)) {
                addIfAbsent(suggestions, file, CleanupReasonCode.TEMPORARY_FILE,
                        CleanupRiskLevel.LOW, "临时或未完成下载文件，可检查是否仍需要");
            }
            if (isZeroByte(file)) {
                addIfAbsent(suggestions, file, CleanupReasonCode.EMPTY_FILE,
                        CleanupRiskLevel.LOW, "文件大小为 0，可检查是否仍需要");
            }
            if (isLargeInstaller(file, extension)) {
                addIfAbsent(suggestions, file, CleanupReasonCode.LARGE_INSTALLER,
                        CleanupRiskLevel.MEDIUM, "这是较大的安装包，可检查是否仍需要");
            }
            if (isLargeArchive(file, extension)) {
                addIfAbsent(suggestions, file, CleanupReasonCode.LARGE_ARCHIVE,
                        CleanupRiskLevel.MEDIUM, "这是较大的压缩包，可检查是否仍需要");
            }
            if (hasSuspiciousName(file)) {
                String reason = isStale(file)
                        ? "文件名像临时文件或副本，且已经较长时间未修改，可检查是否仍需要"
                        : "文件名像临时文件或副本，可检查是否仍需要";
                addIfAbsent(suggestions, file, CleanupReasonCode.SUSPICIOUS_NAME,
                        CleanupRiskLevel.MEDIUM, reason);
            }
            if (isCacheLocation(file)) {
                addIfAbsent(suggestions, file, CleanupReasonCode.CACHE_LOCATION,
                        CleanupRiskLevel.MEDIUM,
                        "文件位于缓存或临时目录，可能可以清理，但请先确认用途");
            }
            if (isTinySuspiciousFile(file)) {
                addIfAbsent(suggestions, file, CleanupReasonCode.TINY_SUSPICIOUS_FILE,
                        CleanupRiskLevel.MEDIUM,
                        "文件很小且名称或位置像临时数据，可能可以清理，请先确认用途");
            }
            if (isBrowserCacheLike(file)) {
                addIfAbsent(suggestions, file, CleanupReasonCode.BROWSER_CACHE,
                        CleanupRiskLevel.MEDIUM,
                        "名称像浏览器缓存资源，且位置或来源也符合缓存特征，可检查是否仍需要");
            }
        }

        return suggestions.values().stream()
                .filter(CleanupSuggestion::isAutoRecommendable)
                .sorted(suggestionComparator())
                .limit(maxSuggestions())
                .toList();
    }

    private void addDuplicateSuggestions(
            List<FmCloudFileIndex> candidates,
            Set<FileIdentity> protectedIdentities,
            Map<FileIdentity, CleanupSuggestion> suggestions
    ) {
        Map<String, List<FmCloudFileIndex>> byHash = new HashMap<>();
        for (FmCloudFileIndex file : candidates) {
            if (!isExecutableCandidate(file)) continue;
            String hash = normalizedHash(file.getContentSha256());
            if (hash != null) byHash.computeIfAbsent(hash, ignored -> new ArrayList<>()).add(file);
        }

        for (List<FmCloudFileIndex> group : byHash.values()) {
            if (group.size() < 2) continue;
            FmCloudFileIndex keeper = chooseKeeper(group, protectedIdentities);
            for (FmCloudFileIndex file : group) {
                if (sameIdentity(file, keeper) || isProtected(file, protectedIdentities)) continue;
                addIfAbsent(suggestions, file, CleanupReasonCode.DUPLICATE_CONTENT,
                        CleanupRiskLevel.LOW, "与其他文件内容相同，可保留一份并检查此副本");
            }
        }
    }

    private FmCloudFileIndex chooseKeeper(
            List<FmCloudFileIndex> group,
            Set<FileIdentity> protectedIdentities
    ) {
        return group.stream()
                .sorted(Comparator
                        .comparing((FmCloudFileIndex file) -> isProtected(file, protectedIdentities))
                        .reversed()
                        .thenComparing(FmCloudFileIndex::getModifiedAtMillis,
                                Comparator.nullsFirst(Comparator.reverseOrder()))
                        .thenComparing(FmCloudFileIndex::getFileUid,
                                Comparator.nullsLast(String::compareTo)))
                .findFirst()
                .orElse(group.get(0));
    }

    private boolean isProtected(FmCloudFileIndex file, Set<FileIdentity> protectedIdentities) {
        return Boolean.TRUE.equals(file.getIsFavorite())
                || protectedIdentities.contains(FileIdentity.from(file))
                || isConfigurationFile(file)
                || isPlaceholderFile(file)
                || isDownloadingOrSyncing(file)
                || isRecycleBinLocation(file);
    }

    private boolean isExecutableCandidate(FmCloudFileIndex file) {
        return file != null
                && file.getFileUid() != null && !file.getFileUid().isBlank()
                && file.getLocalFileId() != null && file.getLocalFileId() > 0
                && Boolean.TRUE.equals(file.getIsPresent())
                && file.getDeletedAt() == null
                && isUuid(file.getFileUid());
    }

    private boolean isConfigurationFile(FmCloudFileIndex file) {
        String extension = extension(file);
        if (CONFIG_EXTENSIONS.contains(extension)) return true;
        String category = lower(file.getCategory());
        String source = lower(file.getSourceType());
        String name = lower(file.getDisplayName());
        return category.contains("config") || source.contains("config")
                || name.contains("config") || name.contains("settings")
                || name.contains("preferences");
    }

    private boolean isPlaceholderFile(FmCloudFileIndex file) {
        String name = lower(file.getDisplayName());
        return name.contains("placeholder") || name.contains("keepfile")
                || name.endsWith(".gitkeep") || name.endsWith(".nomedia");
    }

    private boolean isDownloadingOrSyncing(FmCloudFileIndex file) {
        String firstSeenKind = lower(file.getFirstSeenKind());
        String sourceType = lower(file.getSourceType());
        String note = lower(file.getNote());
        return SYNC_STATES.stream().anyMatch(state -> firstSeenKind.contains(state)
                || sourceType.contains(state) || note.contains(state));
    }

    private boolean hasSuspiciousName(FmCloudFileIndex file) {
        String name = lower(file.getDisplayName());
        return SUSPICIOUS_NAME_MARKERS.stream().anyMatch(name::contains)
                || name.matches(".*(?:\\s|[-_])(?:copy|副本|备份)[-_ ]?[0-9]*\\..*");
    }

    private boolean isCacheLocation(FmCloudFileIndex file) {
        String location = lower(file.getParentDisplayName()) + " " + lower(file.getSourceType());
        return CACHE_LOCATION_MARKERS.stream().anyMatch(location::contains);
    }

    private boolean isBrowserCacheLike(FmCloudFileIndex file) {
        String name = lower(file.getDisplayName());
        String location = lower(file.getParentDisplayName()) + " "
                + lower(file.getSourceType()) + " " + lower(file.getNote());
        boolean urlLikeName = HTTP_NAME_PATTERN.matcher(name).find();
        boolean browserLocation = BROWSER_LOCATION_MARKERS.stream().anyMatch(location::contains);
        boolean cacheLocation = CACHE_LOCATION_MARKERS.stream().anyMatch(location::contains);
        boolean userFileLocation = USER_FILE_LOCATION_MARKERS.stream()
                .anyMatch(location::contains);
        String extension = extension(file);
        boolean temporaryExtension = TEMPORARY_EXTENSIONS.contains(extension)
                || Set.of("cache", "dat", "bin").contains(extension);
        return urlLikeName && !userFileLocation
                && ((browserLocation || cacheLocation) || temporaryExtension)
                && (isStale(file) || browserLocation || cacheLocation);
    }

    private boolean isTinySuspiciousFile(FmCloudFileIndex file) {
        return file.getSizeBytes() != null
                && file.getSizeBytes() > 0
                && file.getSizeBytes() < TINY_FILE_BYTES
                && (hasSuspiciousName(file) || isCacheLocation(file));
    }

    private boolean isStale(FmCloudFileIndex file) {
        if (file.getModifiedAtMillis() == null) return false;
        long ageDays = Duration.between(
                Instant.ofEpochMilli(file.getModifiedAtMillis()), Instant.now()).toDays();
        return ageDays >= STALE_TEMPORARY_DAYS;
    }

    private boolean isRecycleBinLocation(FmCloudFileIndex file) {
        String location = lower(file.getParentDisplayName()) + " " + lower(file.getSourceType());
        return location.contains("recycle") || location.contains("trash")
                || location.contains("回收站") || location.contains("垃圾箱");
    }

    private boolean isZeroByte(FmCloudFileIndex file) {
        return file.getSizeBytes() != null && file.getSizeBytes() == 0L;
    }

    private boolean isLargeInstaller(FmCloudFileIndex file, String extension) {
        return INSTALLER_EXTENSIONS.contains(extension)
                && file.getSizeBytes() != null
                && file.getSizeBytes() >= cleanupProperties.getLargeInstallerBytes();
    }

    private boolean isLargeArchive(FmCloudFileIndex file, String extension) {
        return ARCHIVE_EXTENSIONS.contains(extension)
                && file.getSizeBytes() != null
                && file.getSizeBytes() >= cleanupProperties.getLargeArchiveBytes();
    }

    private void addIfAbsent(
            Map<FileIdentity, CleanupSuggestion> suggestions,
            FmCloudFileIndex file,
            CleanupReasonCode reasonCode,
            CleanupRiskLevel riskLevel,
            String reason
    ) {
        suggestions.putIfAbsent(FileIdentity.from(file), CleanupSuggestion.builder()
                .file(file)
                .reasonCode(reasonCode)
                .riskLevel(riskLevel)
                .reason(reason)
                .build());
    }

    private Comparator<CleanupSuggestion> suggestionComparator() {
        return Comparator
                .comparing(CleanupSuggestion::getRiskLevel,
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(suggestion -> suggestion.getFile().getModifiedAtMillis(),
                        Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(suggestion -> suggestion.getFile().getFileUid(),
                        Comparator.nullsLast(String::compareTo));
    }

    private int maxSuggestions() {
        return Math.max(1, Math.min(cleanupProperties.getMaxSuggestions(), 30));
    }

    private boolean sameIdentity(FmCloudFileIndex left, FmCloudFileIndex right) {
        return FileIdentity.from(left).equals(FileIdentity.from(right));
    }

    private String normalizedHash(String rawHash) {
        if (rawHash == null) return null;
        String hash = rawHash.trim().toLowerCase(Locale.ROOT);
        return SHA256_PATTERN.matcher(hash).matches() ? hash : null;
    }

    private String extension(FmCloudFileIndex file) {
        return lower(file.getExtension()).replaceFirst("^\\.", "");
    }

    private String lower(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private boolean isUuid(String value) {
        try {
            UUID.fromString(value);
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    public record FileIdentity(Long deviceId, String fileUid, Long localFileId) {
        public static FileIdentity from(FmCloudFileIndex file) {
            return new FileIdentity(file.getDeviceId(), file.getFileUid(), file.getLocalFileId());
        }
    }
}
