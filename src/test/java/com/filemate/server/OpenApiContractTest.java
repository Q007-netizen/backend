package com.filemate.server;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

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
    }
}
