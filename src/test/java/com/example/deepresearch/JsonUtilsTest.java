package com.example.deepresearch;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JsonUtilsTest {
    @Test
    void parsesJsonFromMarkdownFence() {
        JsonNode node = JsonUtils.parseObjectFromText("""
                ```json
                {"questions":["one","two"]}
                ```
                """);

        assertEquals("one", node.path("questions").path(0).asText());
    }

    @Test
    void ignoresTextBeforeAndAfterJson() {
        JsonNode node = JsonUtils.parseObjectFromText("""
                sure:
                {"reportMarkdown":"# Title with } inside string"}
                done
                """);

        assertEquals("# Title with } inside string", node.path("reportMarkdown").asText());
    }
}
