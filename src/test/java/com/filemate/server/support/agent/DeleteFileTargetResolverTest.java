package com.filemate.server.support.agent;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.OperationScope;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.FmCloudFileIndexMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;
import org.apache.ibatis.builder.MapperBuilderAssistant;

import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DeleteFileTargetResolverTest {

    private static final String UID_ONE = "11111111-1111-4111-8111-111111111111";
    private static final String UID_TWO = "22222222-2222-4222-8222-222222222222";

    @BeforeAll
    static void initializeMyBatisTableMetadata() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), "delete-file-test"),
                FmCloudFileIndex.class
        );
    }

    @Test
    void exactSelectionPreservesRequestOrder() {
        FmCloudFileIndexMapper mapper = mock(FmCloudFileIndexMapper.class);
        when(mapper.selectList(any())).thenReturn(List.of(
                file(2L, UID_TWO),
                file(1L, UID_ONE)
        ));
        OperationTargetResolver resolver = new OperationTargetResolver(mapper);

        List<FmCloudFileIndex> result = resolver.resolveSelected(
                List.of(UID_ONE, UID_TWO),
                10L
        );

        assertEquals(List.of(1L, 2L), result.stream()
                .map(FmCloudFileIndex::getLocalFileId)
                .toList());
    }

    @Test
    void exactSelectionRejectsDuplicateMissingAndUnexecutableFiles() {
        FmCloudFileIndexMapper mapper = mock(FmCloudFileIndexMapper.class);
        OperationTargetResolver resolver = new OperationTargetResolver(mapper);

        assertValidation(() -> resolver.resolveSelected(List.of(UID_ONE, UID_ONE), 10L));

        when(mapper.selectList(any())).thenReturn(List.of());
        assertValidation(() -> resolver.resolveSelected(List.of(UID_ONE), 10L));

        FmCloudFileIndex unavailable = file(null, UID_ONE);
        when(mapper.selectList(any())).thenReturn(List.of(unavailable));
        assertValidation(() -> resolver.resolveSelected(List.of(UID_ONE), 10L));
    }

    @Test
    void naturalResolutionRequiresExplicitAllAndEnforcesLimits() {
        OperationTargetResolver resolver =
                new OperationTargetResolver(mock(FmCloudFileIndexMapper.class));
        List<FmCloudFileIndex> twoFiles = List.of(file(1L, UID_ONE), file(2L, UID_TWO));

        assertEquals(
                OperationTargetResolver.ResolutionStatus.AMBIGUOUS,
                resolver.resolveNatural(twoFiles, OperationScope.SINGLE, true).status()
        );
        assertEquals(
                OperationTargetResolver.ResolutionStatus.READY,
                resolver.resolveNatural(twoFiles, OperationScope.ALL_MATCHES, true).status()
        );
        assertEquals(
                OperationTargetResolver.ResolutionStatus.READY,
                resolver.resolveNatural(twoFiles, OperationScope.TOP_MATCHES, true).status()
        );
        assertEquals(
                OperationTargetResolver.ResolutionStatus.AMBIGUOUS,
                resolver.resolveNatural(twoFiles, OperationScope.ALL_MATCHES, false).status()
        );

        List<FmCloudFileIndex> tooMany = LongStream.rangeClosed(1, 31)
                .mapToObj(id -> file(
                        id,
                        String.format("00000000-0000-4000-8000-%012d", id)
                ))
                .toList();
        assertEquals(
                OperationTargetResolver.ResolutionStatus.TOO_MANY,
                resolver.resolveNatural(tooMany, OperationScope.ALL_MATCHES, true).status()
        );
        assertEquals(
                OperationTargetResolver.ResolutionStatus.TOO_MANY,
                resolver.resolveNatural(tooMany, OperationScope.SINGLE, true).status()
        );
    }

    @Test
    void naturalResolutionHandlesNoMatchAndMissingLocalIdentity() {
        OperationTargetResolver resolver =
                new OperationTargetResolver(mock(FmCloudFileIndexMapper.class));

        assertEquals(
                OperationTargetResolver.ResolutionStatus.NO_MATCH,
                resolver.resolveNatural(List.of(), OperationScope.SINGLE, true).status()
        );
        assertEquals(
                OperationTargetResolver.ResolutionStatus.NOT_EXECUTABLE,
                resolver.resolveNatural(
                        List.of(file(null, UID_ONE)),
                        OperationScope.SINGLE,
                        true
                ).status()
        );
    }

    private static FmCloudFileIndex file(Long localFileId, String fileUid) {
        FmCloudFileIndex file = new FmCloudFileIndex();
        file.setId(localFileId == null ? 999L : localFileId + 100L);
        file.setDeviceId(10L);
        file.setLocalFileId(localFileId);
        file.setFileUid(fileUid);
        file.setDisplayName("file-" + fileUid);
        file.setIsPresent(true);
        return file;
    }

    private void assertValidation(Runnable action) {
        BusinessException exception = assertThrows(BusinessException.class, action::run);
        assertEquals(ApiErrorCode.VALIDATION_ERROR, exception.getErrorCode());
    }
}
