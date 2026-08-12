package com.filemate.server.support.agent;

import com.filemate.server.config.CleanupProperties;
import com.filemate.server.domain.dto.CleanupIntentDTO;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.CleanupTimeBasis;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.FmCloudFileIndexMapper;
import com.filemate.server.service.IDeviceResolutionService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CleanupCandidateServiceTest {

    @Test
    void resolvesOwnedDeviceAndDropsRowsWithoutExecutableIdentity() {
        FmCloudFileIndexMapper mapper = mock(FmCloudFileIndexMapper.class);
        IDeviceResolutionService devices = mock(IDeviceResolutionService.class);
        CleanupProperties properties = new CleanupProperties();
        properties.setMaxQueryCandidates(100);
        when(devices.resolveOwnedInternalId("device", 7L, "GUEST")).thenReturn(42L);
        when(mapper.selectList(any())).thenReturn(List.of(validFile(), invalidFile()));

        CleanupCandidateService service = new CleanupCandidateService(mapper, devices, properties);
        CleanupIntentDTO intent = new CleanupIntentDTO();
        intent.setAction("CLEANUP_SUGGESTION");
        intent.setTimeBasis(CleanupTimeBasis.DISCOVERED_AT);

        List<FmCloudFileIndex> result = service.findCandidates(intent, "device", 7L, "GUEST");

        assertEquals(1, result.size());
        assertEquals("00000000-0000-4000-8000-000000000001", result.get(0).getFileUid());
    }

    @Test
    void rejectsDeviceThatDoesNotBelongToCurrentPrincipal() {
        FmCloudFileIndexMapper mapper = mock(FmCloudFileIndexMapper.class);
        IDeviceResolutionService devices = mock(IDeviceResolutionService.class);
        when(devices.resolveOwnedInternalId("other-device", 7L, "ACCOUNT")).thenReturn(null);

        CleanupCandidateService service = new CleanupCandidateService(
                mapper, devices, new CleanupProperties());

        BusinessException exception = assertThrows(BusinessException.class, () -> service.findCandidates(
                new CleanupIntentDTO(), "other-device", 7L, "ACCOUNT"));

        assertEquals(ApiErrorCode.DEVICE_NOT_FOUND, exception.getErrorCode());
    }

    private FmCloudFileIndex validFile() {
        FmCloudFileIndex file = new FmCloudFileIndex();
        file.setFileUid("00000000-0000-4000-8000-000000000001");
        file.setLocalFileId(1L);
        return file;
    }

    private FmCloudFileIndex invalidFile() {
        FmCloudFileIndex file = new FmCloudFileIndex();
        file.setFileUid("not-a-uuid");
        file.setLocalFileId(2L);
        return file;
    }
}
