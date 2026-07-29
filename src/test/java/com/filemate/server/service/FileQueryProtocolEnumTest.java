package com.filemate.server.service;

import com.filemate.server.enums.FileQueryCategory;
import com.filemate.server.enums.FileQueryIntent;
import com.filemate.server.enums.FileQuerySortDirection;
import com.filemate.server.enums.FileQuerySortField;
import com.filemate.server.enums.FileQuerySource;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FileQueryProtocolEnumTest {

    @Test
    void enumNamesMatchAndroidProtocol() {
        assertEquals(Set.of(
                "SEARCH", "OPEN", "RENAME", "MOVE_TO_TRASH", "TOGGLE_FAVORITE",
                "ADD_TO_VIRTUAL_CATEGORY", "REMOVE_FROM_VIRTUAL_CATEGORY"
        ), names(FileQueryIntent.values()));
        assertEquals(Set.of(
                "DOCUMENT", "PDF", "WORD", "EXCEL", "PPT", "TEXT", "IMAGE",
                "VIDEO", "AUDIO", "ARCHIVE", "APK", "CODE", "OTHER"
        ), names(FileQueryCategory.values()));
        assertEquals(Set.of("QQ", "DOWNLOADS", "DOCUMENTS"), names(FileQuerySource.values()));
        assertEquals(
                Set.of("MODIFIED_AT", "DISCOVERED_AT", "SIZE", "NAME"),
                names(FileQuerySortField.values())
        );
        assertEquals(Set.of("ASC", "DESC"), names(FileQuerySortDirection.values()));
    }

    private static Set<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).collect(Collectors.toSet());
    }
}
