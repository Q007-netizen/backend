package com.filemate.server.support.agent;

import com.filemate.server.enums.FileQueryCategory;
import com.filemate.server.enums.FileQuerySortDirection;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ActivityQueryProtocolEnumTest {

    @Test
    void enumNamesMatchAndroidActivityProtocol() {
        assertEquals(Set.of(
                "DOCUMENT", "PDF", "WORD", "EXCEL", "PPT", "TEXT", "IMAGE",
                "VIDEO", "AUDIO", "ARCHIVE", "APK", "CODE", "OTHER"
        ), names(FileQueryCategory.values()));
        assertEquals(Set.of("ASC", "DESC"), names(FileQuerySortDirection.values()));
    }

    private static Set<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).collect(Collectors.toSet());
    }
}
