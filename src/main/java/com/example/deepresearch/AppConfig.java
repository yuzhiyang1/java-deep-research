package com.example.deepresearch;

import java.net.URI;
import java.time.Duration;
import java.util.Optional;

/**
 * 应用运行配置。
 *
 * <p>这里统一读取环境变量，业务代码只依赖 AppConfig，避免到处散落
 * System.getenv 和默认值判断。</p>
 */
public record AppConfig(
        String openAiKey,
        URI openAiEndpoint,
        String openAiModel,
        String firecrawlKey,
        URI firecrawlBaseUrl,
        int firecrawlConcurrency,
        int firecrawlSearchLimit,
        int promptCharLimit,
        Duration requestTimeout
) {
    public static AppConfig fromEnv() {
        // 模型接口配置：支持 OpenAI，也支持 OpenAI-compatible 服务。
        String openAiKey = env("OPENAI_KEY", "");
        String openAiEndpoint = env("OPENAI_ENDPOINT", "https://api.openai.com/v1");

        // CUSTOM_MODEL 方便兼容已有环境；OPENAI_MODEL 更适合这个 Java 示例直接使用。
        String openAiModel = Optional.ofNullable(System.getenv("CUSTOM_MODEL"))
                .filter(value -> !value.isBlank())
                .orElse(env("OPENAI_MODEL", "gpt-4o-mini"));

        // 搜索和网页抓取配置：Firecrawl 负责把搜索结果转换成 Markdown。
        String firecrawlKey = env("FIRECRAWL_KEY", "");
        String firecrawlBaseUrl = env("FIRECRAWL_BASE_URL", "https://api.firecrawl.dev/v2");

        return new AppConfig(
                openAiKey,
                URI.create(stripTrailingSlash(openAiEndpoint)),
                openAiModel,
                firecrawlKey,
                URI.create(stripTrailingSlash(firecrawlBaseUrl)),
                envInt("FIRECRAWL_CONCURRENCY", 2),
                envInt("FIRECRAWL_SEARCH_LIMIT", 5),
                envInt("CONTEXT_CHAR_LIMIT", 120_000),
                Duration.ofSeconds(envInt("REQUEST_TIMEOUT_SECONDS", 90))
        );
    }

    public void requireRuntimeKeys() {
        // 启动时尽早失败，避免跑到一半才发现缺少密钥。
        if (openAiKey.isBlank()) {
            throw new IllegalStateException("缺少 OPENAI_KEY，请先在环境变量里配置模型 API Key。");
        }
        if (firecrawlKey.isBlank()) {
            throw new IllegalStateException("缺少 FIRECRAWL_KEY，请先在环境变量里配置 Firecrawl API Key。");
        }
    }

    private static String env(String name, String defaultValue) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? defaultValue : value;
    }

    private static int envInt(String name, int defaultValue) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }

    private static String stripTrailingSlash(String value) {
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }
}
