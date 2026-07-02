package com.example.deepresearch;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JsonUtilsTest {
    @Test
    void parsesJsonFromMarkdownFence() {
        // 模型经常用 Markdown 代码块包裹 JSON，解析工具需要能吃下这种格式。
        JsonNode node = JsonUtils.parseObjectFromText("""
                ```json
                {"questions":["one","two"]}
                ```
                """);

        assertEquals("one", node.path("questions").path(0).asText());
    }

    @Test
    void ignoresTextBeforeAndAfterJson() {
        // 如果模型在 JSON 前后加了少量说明，也应该能提取出真正的 JSON 对象。
        JsonNode node = JsonUtils.parseObjectFromText("""
                sure:
                {"reportMarkdown":"# Title with } inside string"}
                done
                """);

        assertEquals("# Title with } inside string", node.path("reportMarkdown").asText());
    }
}
