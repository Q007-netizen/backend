package com.filemate.server.support.agent;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.filemate.server.domain.dto.FileSearchParams;
import com.filemate.server.domain.dto.MoveIntentDTO;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.enums.FileQuerySortDirection;
import com.filemate.server.enums.FileQuerySortField;
import com.filemate.server.enums.FileQueryTimeField;
import com.filemate.server.mapper.FmCloudFileIndexMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FileSearchServiceSortTest {

    @BeforeAll
    static void initializeMyBatisTableMetadata() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), "file-search-sort-test"),
                FmCloudFileIndex.class
        );
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void findUsesRequestedSortStableTieBreakerAndExplicitLimit() {
        FmCloudFileIndexMapper mapper = mock(FmCloudFileIndexMapper.class);
        when(mapper.selectList(any())).thenReturn(List.of());
        FileSearchService service = new FileSearchService(mapper);
        FileSearchParams params = new FileSearchParams();
        params.setFileType("IMAGE");
        params.setSortField(FileQuerySortField.MODIFIED_AT);
        params.setSortDirection(FileQuerySortDirection.DESC);
        params.setLimit(3);

        service.searchForFind(params, 10L);

        ArgumentCaptor<LambdaQueryWrapper> captor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(mapper).selectList(captor.capture());
        String sql = captor.getValue().getSqlSegment().toLowerCase();
        assertTrue(sql.contains("modified_at_millis desc"));
        assertTrue(sql.contains("id asc"));
        assertTrue(sql.contains("limit 3"));
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void operationWithoutCountReadsThirtyOneRowsForOverflowDetection() {
        FmCloudFileIndexMapper mapper = mock(FmCloudFileIndexMapper.class);
        when(mapper.selectList(any())).thenReturn(List.of());
        FileSearchService service = new FileSearchService(mapper);
        MoveIntentDTO params = new MoveIntentDTO();
        params.setSortField(FileQuerySortField.DISCOVERED_AT);
        params.setSortDirection(FileQuerySortDirection.ASC);

        service.searchForOperation(params, 10L);

        ArgumentCaptor<LambdaQueryWrapper> captor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(mapper).selectList(captor.capture());
        String sql = captor.getValue().getSqlSegment().toLowerCase();
        assertTrue(sql.contains("discovered_at_millis asc"));
        assertTrue(sql.contains("limit 31"));
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void operationCanFilterDiscoveredDateAndStrictNormalizedSizeInClientTimezone() {
        FmCloudFileIndexMapper mapper = mock(FmCloudFileIndexMapper.class);
        when(mapper.selectList(any())).thenReturn(List.of());
        FileSearchService service = new FileSearchService(mapper);
        MoveIntentDTO params = new MoveIntentDTO();
        params.setDateFrom("2026-08-12");
        params.setDateTo("2026-08-12");
        params.setTimeField(FileQueryTimeField.DISCOVERED_AT);
        params.setSizeMax(10_239L);

        service.searchForOperation(params, 10L, "Asia/Shanghai");

        ArgumentCaptor<LambdaQueryWrapper> captor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(mapper).selectList(captor.capture());
        String sql = captor.getValue().getSqlSegment().toLowerCase();
        assertTrue(sql.contains("discovered_at_millis >="));
        assertTrue(sql.contains("discovered_at_millis <"));
        assertTrue(sql.contains("size_bytes <="));
    }

    @ParameterizedTest
    @MethodSource("sortCases")
    @SuppressWarnings({"rawtypes", "unchecked"})
    void supportsEverySortFieldInBothDirections(
            FileQuerySortField field,
            FileQuerySortDirection direction,
            String expectedSql
    ) {
        FmCloudFileIndexMapper mapper = mock(FmCloudFileIndexMapper.class);
        when(mapper.selectList(any())).thenReturn(List.of());
        FileSearchService service = new FileSearchService(mapper);
        FileSearchParams params = new FileSearchParams();
        params.setSortField(field);
        params.setSortDirection(direction);
        params.setLimit(1);

        service.searchForFind(params, 10L);

        ArgumentCaptor<LambdaQueryWrapper> captor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(mapper).selectList(captor.capture());
        assertTrue(captor.getValue().getSqlSegment().toLowerCase().contains(expectedSql));
    }

    private static Stream<Arguments> sortCases() {
        return Stream.of(
                Arguments.of(FileQuerySortField.MODIFIED_AT,
                        FileQuerySortDirection.ASC, "modified_at_millis asc"),
                Arguments.of(FileQuerySortField.MODIFIED_AT,
                        FileQuerySortDirection.DESC, "modified_at_millis desc"),
                Arguments.of(FileQuerySortField.DISCOVERED_AT,
                        FileQuerySortDirection.ASC, "discovered_at_millis asc"),
                Arguments.of(FileQuerySortField.DISCOVERED_AT,
                        FileQuerySortDirection.DESC, "discovered_at_millis desc"),
                Arguments.of(FileQuerySortField.SIZE,
                        FileQuerySortDirection.ASC, "size_bytes asc"),
                Arguments.of(FileQuerySortField.SIZE,
                        FileQuerySortDirection.DESC, "size_bytes desc"),
                Arguments.of(FileQuerySortField.NAME,
                        FileQuerySortDirection.ASC, "display_name asc"),
                Arguments.of(FileQuerySortField.NAME,
                        FileQuerySortDirection.DESC, "display_name desc")
        );
    }
}
