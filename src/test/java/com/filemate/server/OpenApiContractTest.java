package com.filemate.server;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenApiContractTest {

    @Test
    @SuppressWarnings("unchecked")
    void twoStageAgentContractIsValidYamlAndMatchesCandidateLimit() throws Exception {
        Map<String, Object> document = new Yaml().load(
                Files.readString(Path.of("openapi.yaml"))
        );
        Map<String, Object> paths = (Map<String, Object>) document.get("paths");
        assertNotNull(paths.get("/agent/file-query-plans"));

        Map<String, Object> components = (Map<String, Object>) document.get("components");
        Map<String, Object> schemas = (Map<String, Object>) components.get("schemas");
        Map<String, Object> sendMessage = (Map<String, Object>) schemas.get("SendMessageRequest");
        Map<String, Object> properties = (Map<String, Object>) sendMessage.get("properties");
        Map<String, Object> candidates =
                (Map<String, Object>) properties.get("candidateFiles");

        assertEquals(30, candidates.get("maxItems"));
        assertNotNull(properties.get("queryPlanId"));
        assertNotNull(properties.get("assistantTone"));
        assertNotNull(properties.get("customToneInstruction"));

        Map<String, Object> agentFile = (Map<String, Object>) schemas.get("AgentFile");
        var agentFileRequired = (java.util.List<Object>) agentFile.get("required");
        assertFalse(agentFileRequired.contains("localFileId"));
        Map<String, Object> localFileId =
                (Map<String, Object>) ((Map<String, Object>) agentFile.get("properties"))
                        .get("localFileId");
        assertEquals(java.util.List.of("integer", "null"), localFileId.get("type"));

        Map<String, Object> agentChatRequest =
                (Map<String, Object>) schemas.get("AgentChatRequest");
        Map<String, Object> chatRequestProperties =
                (Map<String, Object>) agentChatRequest.get("properties");
        Map<String, Object> selectedFileUids =
                (Map<String, Object>) chatRequestProperties.get("selectedFileUids");
        assertEquals(30, selectedFileUids.get("maxItems"));
        assertEquals(true, selectedFileUids.get("uniqueItems"));
        assertNotNull(chatRequestProperties.get("clientRequestId"));
        assertNotNull(chatRequestProperties.get("timezone"));
        assertNotNull(chatRequestProperties.get("virtualCategories"));

        Map<String, Object> agentChatResponse =
                (Map<String, Object>) schemas.get("AgentChatResponse");
        Map<String, Object> chatResponseProperties =
                (Map<String, Object>) agentChatResponse.get("properties");
        Map<String, Object> responseType =
                (Map<String, Object>) chatResponseProperties.get("responseType");
        Map<String, Object> route =
                (Map<String, Object>) chatResponseProperties.get("route");
        assertTrue(((java.util.List<Object>) responseType.get("enum"))
                .contains("CONFIRMATION_REQUIRED"));
        assertTrue(((java.util.List<Object>) responseType.get("enum"))
                .contains("LOCAL_ACTIVITY_QUERY_PLAN"));
        assertTrue(((java.util.List<Object>) route.get("enum"))
                .contains("DELETE_FILE"));
        assertTrue(((java.util.List<Object>) route.get("enum"))
                .containsAll(java.util.List.of("ACTIVITY", "RENAME", "MOVE", "FAVORITE", "CATEGORY")));
        assertNotNull(chatResponseProperties.get("activityQueryPlan"));
        assertNotNull(chatResponseProperties.get("plan"));

        Map<String, Object> agentAction = (Map<String, Object>) schemas.get("AgentAction");
        assertTrue(((java.util.List<Object>) agentAction.get("enum"))
                .contains("CREATE_VIRTUAL_CATEGORY"));

        Map<String, Object> planResult = (Map<String, Object>) schemas.get("PlanResultRequest");
        Map<String, Object> planResultProperties =
                (Map<String, Object>) planResult.get("properties");
        assertNotNull(planResultProperties.get("errorCode"));
        assertNotNull(planResultProperties.get("message"));
    }
}
