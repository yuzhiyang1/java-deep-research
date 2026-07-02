package com.example.deepresearch;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.util.ArrayList;
import java.util.List;

/**
 * JSON 工具。
 *
 * <p>模型有时会把 JSON 包在 Markdown 代码块里，甚至在 JSON 前后加解释文本。
 * 这里做宽松解析，只取输出中的第一个完整 JSON 对象。</p>
 */
public final class JsonUtils {
    private static final ObjectMapper MAPPER = new ObjectMapper().registerModule(new JavaTimeModule());

    private JsonUtils() {
    }

    public static ObjectMapper mapper() {
        return MAPPER;
    }

    public static JsonNode parseObjectFromText(String text) {
        // 先从自由文本里切出 JSON，再交给 Jackson 做严格解析。
        String json = extractFirstObject(text);
        try {
            return MAPPER.readTree(json);
        } catch (Exception e) {
            throw new IllegalArgumentException("无法从 LLM 输出中解析 JSON：" + text, e);
        }
    }

    public static List<String> stringArray(JsonNode node) {
        // 统一把 JSON 数组转换成非空字符串列表。
        List<String> values = new ArrayList<>();
        if (!node.isArray()) {
            return values;
        }
        for (JsonNode item : node) {
            String value = item.asText("");
            if (!value.isBlank()) {
                values.add(value);
            }
        }
        return values;
    }

    private static String extractFirstObject(String text) {
        String cleaned = text == null ? "" : text.trim();
        if (cleaned.startsWith("```")) {
            // 去掉最外层 ```json ... ```，保留里面的正文。
            cleaned = cleaned.replaceFirst("^```[a-zA-Z]*\\s*", "");
            cleaned = cleaned.replaceFirst("\\s*```$", "");
        }

        int start = cleaned.indexOf('{');
        if (start < 0) {
            throw new IllegalArgumentException("没有找到 JSON 对象：" + text);
        }

        boolean inString = false;
        boolean escaped = false;
        int depth = 0;
        // 逐字符扫描，避免字符串里的 } 被误判成 JSON 结束。
        for (int i = start; i < cleaned.length(); i++) {
            char c = cleaned.charAt(i);
            if (escaped) {
                escaped = false;
                continue;
            }
            if (c == '\\') {
                escaped = true;
                continue;
            }
            if (c == '"') {
                inString = !inString;
                continue;
            }
            if (inString) {
                continue;
            }
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return cleaned.substring(start, i + 1);
                }
            }
        }

        throw new IllegalArgumentException("JSON 对象括号不完整：" + text);
    }
}
