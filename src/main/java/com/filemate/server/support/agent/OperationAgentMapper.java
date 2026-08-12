package com.filemate.server.support.agent;

import com.filemate.server.domain.dto.CandidateFileDTO;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.domain.vo.AgentFileVO;

import java.util.List;

/** 文件操作智能体共用的可信索引到协议模型转换。 */
public final class OperationAgentMapper {

    private OperationAgentMapper() {
    }

    public static List<CandidateFileDTO> toCandidates(List<FmCloudFileIndex> files) {
        return files.stream().map(OperationAgentMapper::toCandidate).toList();
    }

    public static List<AgentFileVO> toAgentFiles(
            List<FmCloudFileIndex> files,
            String publicDeviceId
    ) {
        return files.stream()
                .map(file -> AgentFileVO.builder()
                        .fileUid(file.getFileUid())
                        .deviceId(publicDeviceId)
                        .localFileId(file.getLocalFileId())
                        .displayName(file.getDisplayName())
                        .extension(file.getExtension())
                        .category(file.getCategory())
                        .sizeBytes(file.getSizeBytes())
                        .modifiedAtMillis(file.getModifiedAtMillis())
                        .parentDisplayName(file.getParentDisplayName())
                        .build())
                .toList();
    }

    private static CandidateFileDTO toCandidate(FmCloudFileIndex file) {
        CandidateFileDTO candidate = new CandidateFileDTO();
        candidate.setLocalId(file.getLocalFileId());
        candidate.setDisplayName(file.getDisplayName());
        candidate.setMimeType(file.getMimeType());
        candidate.setSizeBytes(file.getSizeBytes() == null ? 0L : file.getSizeBytes());
        candidate.setModifiedAtMillis(
                file.getModifiedAtMillis() == null ? 0L : file.getModifiedAtMillis());
        candidate.setCategory(file.getCategory());
        candidate.setFavorite(Boolean.TRUE.equals(file.getIsFavorite()));
        candidate.setNote(file.getNote());
        candidate.setParentDisplayName(file.getParentDisplayName());
        return candidate;
    }
}
