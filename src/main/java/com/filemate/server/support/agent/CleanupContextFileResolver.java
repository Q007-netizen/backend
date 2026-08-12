package com.filemate.server.support.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.mapper.FmCloudFileIndexMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 将最近一次 SEARCH_RESULT 的只读消息引用解析为当前仍有效的可信文件索引。
 * 文件顺序保持与用户上一轮看到的一致；失效文件允许跳过，因为 CLEANUP 不执行操作。
 */
@Service
@RequiredArgsConstructor
public class CleanupContextFileResolver {

    private final FmCloudFileIndexMapper fileIndexMapper;

    public Resolution resolve(
            List<ConversationFileListContext.FileRefEntry> references,
            Long internalDeviceId
    ) {
        if (references == null || references.isEmpty() || internalDeviceId == null) {
            return new Resolution(0, List.of(), 0);
        }

        List<ConversationFileListContext.FileRefEntry> boundedReferences = references.stream()
                .limit(ConversationFileListContext.MAX_CONTEXT_FILES)
                .toList();
        List<String> referencedUids = boundedReferences.stream()
                .map(ConversationFileListContext.FileRefEntry::fileUid)
                .map(this::normalizeUuid)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (referencedUids.isEmpty()) {
            return new Resolution(boundedReferences.size(), List.of(), boundedReferences.size());
        }

        List<FmCloudFileIndex> currentFiles = fileIndexMapper.selectList(
                new LambdaQueryWrapper<FmCloudFileIndex>()
                        .eq(FmCloudFileIndex::getDeviceId, internalDeviceId)
                        .in(FmCloudFileIndex::getFileUid, referencedUids)
                        .eq(FmCloudFileIndex::getIsPresent, true)
                        .isNull(FmCloudFileIndex::getDeletedAt)
        );
        Map<String, FmCloudFileIndex> byUid = currentFiles.stream()
                .filter(file -> file != null && file.getFileUid() != null)
                .collect(Collectors.toMap(
                        file -> file.getFileUid().toLowerCase(),
                        Function.identity(),
                        (left, right) -> left
                ));

        List<FmCloudFileIndex> resolved = new ArrayList<>();
        LinkedHashSet<String> seenUids = new LinkedHashSet<>();
        for (ConversationFileListContext.FileRefEntry reference : boundedReferences) {
            String snapshotUid = normalizeUuid(reference.fileUid());
            FmCloudFileIndex file = snapshotUid == null
                    ? null : byUid.get(snapshotUid.toLowerCase());
            if (!matchesSnapshot(file, reference.fileUid())
                    || !hasExecutableIdentity(file)
                    || !seenUids.add(file.getFileUid().toLowerCase())) {
                continue;
            }
            resolved.add(file);
        }
        int unavailableCount = Math.max(0, boundedReferences.size() - resolved.size());
        return new Resolution(
                boundedReferences.size(), List.copyOf(resolved), unavailableCount);
    }

    private boolean matchesSnapshot(FmCloudFileIndex file, String snapshotUid) {
        return file != null && file.getFileUid() != null && snapshotUid != null
                && file.getFileUid().equalsIgnoreCase(snapshotUid);
    }

    private boolean hasExecutableIdentity(FmCloudFileIndex file) {
        if (file.getLocalFileId() == null || file.getLocalFileId() <= 0
                || file.getFileUid() == null || file.getFileUid().isBlank()) {
            return false;
        }
        try {
            UUID.fromString(file.getFileUid());
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private String normalizeUuid(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return UUID.fromString(value.trim()).toString();
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    public record Resolution(
            int referencedCount,
            List<FmCloudFileIndex> files,
            int unavailableCount
    ) {
    }
}
