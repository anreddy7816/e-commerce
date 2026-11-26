package com.foodstore.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.foodstore.support.IntegrationTest;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Keeps {@code docs/openapi.json} (the contract the frontends generate types from) in sync with the code.
 * After an intentional API change run: {@code UPDATE_OPENAPI=true ./mvnw verify} and commit the file.
 */
class OpenApiSnapshotIT extends IntegrationTest {

    private static final Path SNAPSHOT = Path.of("..", "docs", "openapi.json");

    @Test
    void openApiMatchesCommittedSnapshot() throws Exception {
        String raw = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode actual = json.readTree(raw);
        // the server URL depends on how the test runs; it isn't part of the contract
        ((com.fasterxml.jackson.databind.node.ObjectNode) actual).remove("servers");
        String pretty = json.copy().enable(SerializationFeature.INDENT_OUTPUT)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .writeValueAsString(json.treeToValue(actual, Object.class)) + "\n";

        if ("true".equalsIgnoreCase(System.getenv("UPDATE_OPENAPI"))) {
            Files.writeString(SNAPSHOT, pretty, StandardCharsets.UTF_8);
            return;
        }
        assertThat(Files.exists(SNAPSHOT))
                .as("docs/openapi.json missing — run with UPDATE_OPENAPI=true").isTrue();
        JsonNode expected = json.readTree(Files.readString(SNAPSHOT, StandardCharsets.UTF_8));
        assertThat(json.readTree(pretty))
                .as("API contract changed. If intended, run with UPDATE_OPENAPI=true and commit docs/openapi.json")
                .isEqualTo(expected);
    }
}
