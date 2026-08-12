package com.filemate.server.support.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.OperationScope;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.FmCloudFileIndexMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 在服务端可信文件索引中解析所有变更型智能体的目标。 */
@Service
@RequiredArgsConstructor
public class OperationTargetResolver {

    public static final int MAX_TARGET_COUNT = 30;

    private final FmCloudFileIndexMapper fileIndexMapper;

    public List<FmCloudFileIndex> resolveSelected(
            List<String> selectedFileUids,
            Long internalDeviceId
    ) {
        if (selectedFileUids == null || selectedFileUids.isEmpty()) {
            return List.of();
        }
        if (selectedFileUids.size() > MAX_TARGET_COUNT) {
            throw invalidSelection();
        }

        Set<String> unique = new HashSet<>();
        List<String> normalizedUids = selectedFileUids.stream()
                .map(this::normalizeUuid)
                .peek(uid -> {
                    if (!unique.add(uid)) {
                        throw invalidSelection();
                    }
                })
                .toList();
        List<FmCloudFileIndex> storedFiles = fileIndexMapper.selectList(
                new LambdaQueryWrapper<FmCloudFileIndex>()
                        .eq(FmCloudFileIndex::getDeviceId, internalDeviceId)
                        .in(FmCloudFileIndex::getFileUid, normalizedUids)
                        .isNull(FmCloudFileIndex::getDeletedAt)
                        .eq(FmCloudFileIndex::getIsPresent, true)
        );
        Map<String, FmCloudFileIndex> byUid = new LinkedHashMap<>();
        for (FmCloudFileIndex file : storedFiles) {
            if (file.getFileUid() != null) {
                byUid.put(file.getFileUid().toLowerCase(Locale.ROOT), file);
            }
        }
        if (byUid.size() != normalizedUids.size()) {
            throw invalidSelection();
        }
        List<FmCloudFileIndex> orderedFiles = normalizedUids.stream().map(byUid::get).toList();
        if (orderedFiles.stream().anyMatch(file -> !isExecutable(file))) {
            throw invalidSelection();
        }
        return orderedFiles;
    }

    public Resolution resolveNatural(
            List<FmCloudFileIndex> matchedFiles,
            OperationScope scope,
            boolean multipleAllowed
    ) {
        List<FmCloudFileIndex> files = matchedFiles == null ? List.of() : List.copyOf(matchedFiles);
        if (files.isEmpty()) {
            return new Resolution(ResolutionStatus.NO_MATCH, files);
        }
        if (files.size() > MAX_TARGET_COUNT) {
            return new Resolution(ResolutionStatus.TOO_MANY, files);
        }
        boolean explicitAll = scope == OperationScope.ALL_MATCHES
                || scope == OperationScope.TOP_MATCHES;
        if (files.size() > 1 && (!multipleAllowed || !explicitAll)) {
            return new Resolution(ResolutionStatus.AMBIGUOUS, files);
        }
        if (files.stream().anyMatch(file -> !isExecutable(file))) {
            return new Resolution(ResolutionStatus.NOT_EXECUTABLE, files);
        }
        return new Resolution(ResolutionStatus.READY, files);
    }

    private boolean isExecutable(FmCloudFileIndex file) {
        return file != null
                && file.getLocalFileId() != null
                && file.getLocalFileId() > 0
                && file.getFileUid() != null
                && !file.getFileUid().isBlank();
    }

    private String normalizeUuid(String rawUid) {
        if (rawUid == null || rawUid.isBlank()) {
            throw invalidSelection();
        }
        try {
            String normalized = UUID.fromString(rawUid.trim()).toString();
            if (!normalized.equalsIgnoreCase(rawUid.trim())) {
                throw invalidSelection();
            }
            return normalized;
        } catch (IllegalArgumentException exception) {
            throw invalidSelection();
        }
    }

    private BusinessException invalidSelection() {
        return new BusinessException(
                ApiErrorCode.VALIDATION_ERROR,
                "所选文件不存在、不可用或不属于当前设备"
        );
    }

    public enum ResolutionStatus {
        NO_MATCH,
        AMBIGUOUS,
        TOO_MANY,
        NOT_EXECUTABLE,
        READY
    }

    public record Resolution(ResolutionStatus status, List<FmCloudFileIndex> files) {
    }
}
