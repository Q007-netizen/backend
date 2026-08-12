package com.filemate.server.support.agent;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CleanupSuggestionTest {

    @Test
    void highRiskSuggestionIsNotAutoRecommendable() {
        CleanupSuggestion suggestion = CleanupSuggestion.builder()
                .reasonCode(CleanupReasonCode.LARGE_INSTALLER)
                .riskLevel(CleanupRiskLevel.HIGH)
                .reason("需要用户进一步确认")
                .build();

        assertFalse(suggestion.isAutoRecommendable());
    }

    @Test
    void lowAndMediumRiskSuggestionsCanBeRecommended() {
        assertTrue(CleanupRiskLevel.LOW.isAutoRecommendable());
        assertTrue(CleanupRiskLevel.MEDIUM.isAutoRecommendable());
    }
}
