package com.example.deepresearch;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

/**
 * Firecrawl 搜索客户端。
 *
 * <p>Firecrawl 的 search 接口可以同时完成“搜索网页”和“抓取网页正文”，
 * 这里统一请求 Markdown 格式，方便后续直接交给大模型处理。</p>
 */
public final class FirecrawlClient {
    private final AppConfig config;
    private final ObjectMapper mapper = JsonUtils.mapper();
    private final HttpClient httpClient;

    public FirecrawlClient(AppConfig config) {
        this.config = config;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(config.requestTimeout())
                .build();
    }

    public List<SearchItem> search(String query) throws Exception {
        // 请求体尽量保持小而明确：只查 web，并要求返回 Markdown。
        ObjectNode body = mapper.createObjectNode();
        body.put("query", query);
        body.put("limit", config.firecrawlSearchLimit());
        body.put("timeout", 60_000);
        body.putArray("sources").add("web");

        // Firecrawl v2 文档推荐 formats: [{"type":"markdown"}]，这样 search 会同时抓网页正文。
        ObjectNode scrapeOptions = body.putObject("scrapeOptions");
        ObjectNode markdownFormat = mapper.createObjectNode();
        markdownFormat.put("type", "markdown");
        scrapeOptions.putArray("formats").add(markdownFormat);

        HttpRequest request = HttpRequest.newBuilder(searchEndpoint())
                .timeout(config.requestTimeout())
                .header("Authorization", "Bearer " + config.firecrawlKey())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            // 保留响应体，调试 API Key、额度、限流问题时会很有用。
            throw new IllegalStateException("Firecrawl HTTP " + response.statusCode() + ": " + response.body());
        }

        JsonNode root = mapper.readTree(response.body());
        if (!root.path("success").asBoolean(true)) {
            throw new IllegalStateException("Firecrawl 返回失败：" + response.body());
        }
        return parseSearchItems(root);
    }

    private URI searchEndpoint() {
        // 允许用户把 FIRECRAWL_BASE_URL 配成根地址，也允许直接配到 /search。
        String base = config.firecrawlBaseUrl().toString();
        if (base.endsWith("/search")) {
            return URI.create(base);
        }
        return URI.create(base + "/search");
    }

    private List<SearchItem> parseSearchItems(JsonNode root) {
        List<SearchItem> items = new ArrayList<>();
        JsonNode data = root.path("data");

        // 兼容 data: [...] 和 data.web: [...] 两种返回形态，降低 API 版本差异带来的心智负担。
        if (data.isArray()) {
            appendItems(items, data);
        } else {
            appendItems(items, data.path("web"));
        }
        return items;
    }

    private void appendItems(List<SearchItem> items, JsonNode array) {
        if (!array.isArray()) {
            return;
        }
        for (JsonNode node : array) {
            String url = node.path("url").asText("");
            String title = node.path("title").asText("");
            String markdown = node.path("markdown").asText("");
            if (markdown.isBlank()) {
                // 没拿到正文时，用标题和摘要兜底，至少让模型知道这个结果的大概内容。
                markdown = title + "\n\n" + node.path("description").asText("");
            }
            items.add(new SearchItem(url, title, markdown));
        }
    }
}
