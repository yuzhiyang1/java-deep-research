package com.example.deepresearch;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/**
 * 最小 OpenAI-compatible Chat Completions 客户端。
 *
 * <p>项目只需要一次性文本生成，所以没有引入完整 SDK。这样依赖更少，
 * 也方便看清楚 HTTP 请求和响应解析过程。</p>
 */
public final class OpenAiCompatibleClient {
    private final AppConfig config;
    private final ObjectMapper mapper = JsonUtils.mapper();
    private final HttpClient httpClient;

    public OpenAiCompatibleClient(AppConfig config) {
        this.config = config;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(config.requestTimeout())
                .build();
    }

    public JsonNode generateJson(String systemPrompt, String userPrompt) {
        // 上层都要求模型输出 JSON，这里统一完成“调用模型 + 解析 JSON”。
        String text = generateText(systemPrompt, userPrompt);
        return JsonUtils.parseObjectFromText(text);
    }

    private String generateText(String systemPrompt, String userPrompt) {
        try {
            ObjectNode body = mapper.createObjectNode();
            body.put("model", config.openAiModel());

            // Chat Completions 标准消息格式：system 约束角色，user 放具体任务。
            ArrayNode messages = body.putArray("messages");
            messages.add(message("system", systemPrompt));
            messages.add(message("user", userPrompt));

            // 这里不强制 response_format，方便兼容 OpenRouter / 本地模型等 OpenAI-like 服务。
            HttpRequest request = HttpRequest.newBuilder(chatCompletionsEndpoint())
                    .timeout(config.requestTimeout())
                    .header("Authorization", "Bearer " + config.openAiKey())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("LLM HTTP " + response.statusCode() + ": " + response.body());
            }

            JsonNode root = mapper.readTree(response.body());
            // 只读取最常见的 choices[0].message.content。
            String content = root.path("choices").path(0).path("message").path("content").asText("");
            if (content.isBlank()) {
                throw new IllegalStateException("LLM 响应里没有 choices[0].message.content：" + response.body());
            }
            return content;
        } catch (Exception e) {
            throw new IllegalStateException("调用 LLM 失败：" + e.getMessage(), e);
        }
    }

    private URI chatCompletionsEndpoint() {
        // 允许用户把 OPENAI_ENDPOINT 配成 /v1，也允许直接配成 /chat/completions。
        String base = config.openAiEndpoint().toString();
        if (base.endsWith("/chat/completions")) {
            return URI.create(base);
        }
        return URI.create(base + "/chat/completions");
    }

    private ObjectNode message(String role, String content) {
        ObjectNode node = mapper.createObjectNode();
        node.put("role", role);
        node.put("content", content);
        return node;
    }
}
