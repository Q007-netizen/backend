package com.filemate.server.support.agent;

import com.filemate.server.config.CleanupProperties;
import com.filemate.server.domain.po.FmCloudFileIndex;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CleanupSuggestionRuleEngineTest {

    private final CleanupProperties properties = new CleanupProperties();
    private final CleanupSuggestionRuleEngine engine = new CleanupSuggestionRuleEngine(properties);

    @Test
    void temporaryFileProducesLowRiskSuggestion() {
        FmCloudFileIndex file = file(1, "draft.part", "part", 1L);

        List<CleanupSuggestion> result = engine.suggest(List.of(file));

        assertEquals(1, result.size());
        assertEquals(CleanupReasonCode.TEMPORARY_FILE, result.get(0).getReasonCode());
        assertEquals(CleanupRiskLevel.LOW, result.get(0).getRiskLevel());
    }

    @Test
    void zeroByteRuleExcludesFavoriteConfigPlaceholderSyncAndActivePlanFiles() {
        FmCloudFileIndex favorite = file(1, "favorite.txt", "txt", 0L);
        favorite.setIsFavorite(true);
        FmCloudFileIndex config = file(2, "settings.json", "json", 0L);
        FmCloudFileIndex placeholder = file(3, ".gitkeep", "gitkeep", 0L);
        FmCloudFileIndex syncing = file(4, "pending.txt", "txt", 0L);
        syncing.setFirstSeenKind("DOWNLOADING");
        FmCloudFileIndex active = file(5, "active.txt", "txt", 0L);

        List<CleanupSuggestion> result = engine.suggest(
                List.of(favorite, config, placeholder, syncing, active),
                Set.of(CleanupSuggestionRuleEngine.FileIdentity.from(active)));

        assertTrue(result.isEmpty());
    }

    @Test
    void duplicateContentKeepsFavoriteAndSuggestsOnlyTheOtherCopy() {
        String hash = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        FmCloudFileIndex favorite = file(1, "keeper.txt", "txt", 100L);
        favorite.setContentSha256(hash);
        favorite.setIsFavorite(true);
        FmCloudFileIndex duplicate = file(2, "copy.txt", "txt", 200L);
        duplicate.setContentSha256(hash);

        List<CleanupSuggestion> result = engine.suggest(List.of(favorite, duplicate));

        assertEquals(1, result.size());
        assertEquals(2L, result.get(0).getFile().getLocalFileId());
        assertEquals(CleanupReasonCode.DUPLICATE_CONTENT, result.get(0).getReasonCode());
    }

    @Test
    void largeInstallersAndArchivesAreMediumRiskAndUseReviewLanguage() {
        FmCloudFileIndex installer = file(1, "app.apk", "apk", 104857600L);
        FmCloudFileIndex archive = file(2, "backup.zip", "zip", 524288000L);

        List<CleanupSuggestion> result = engine.suggest(List.of(installer, archive));

        assertEquals(2, result.size());
        assertEquals(CleanupRiskLevel.MEDIUM, result.get(0).getRiskLevel());
        assertTrue(result.stream().allMatch(item -> item.getReason().contains("可检查是否仍需要")));
        assertFalse(result.stream().anyMatch(item -> item.getRiskLevel() == CleanupRiskLevel.HIGH));
    }

    @Test
    void invalidOrDeletedFilesNeverEnterSuggestions() {
        FmCloudFileIndex invalidUid = file(1, "invalid.txt", "txt", 0L);
        invalidUid.setFileUid("not-a-uuid");
        FmCloudFileIndex deleted = file(2, "deleted.txt", "txt", 0L);
        deleted.setDeletedAt(Instant.now());
        FmCloudFileIndex absent = file(3, "absent.txt", "txt", 0L);
        absent.setIsPresent(false);

        assertTrue(engine.suggest(List.of(invalidUid, deleted, absent)).isEmpty());
    }

    private FmCloudFileIndex file(long id, String name, String extension, long size) {
        FmCloudFileIndex file = new FmCloudFileIndex();
        file.setId(id);
        file.setDeviceId(42L);
        file.setFileUid(String.format("00000000-0000-4000-8000-%012d", id));
        file.setLocalFileId(id);
        file.setDisplayName(name);
        file.setExtension(extension);
        file.setSizeBytes(size);
        file.setModifiedAtMillis(1_000L - id);
        file.setIsPresent(true);
        return file;
    }
}
