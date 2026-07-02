package com.example.deepresearch;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

/**
 * 核心研究流程，对应原项目 src/deep-research.ts。
 */
public final class DeepResearchService implements AutoCloseable {
    private final AppConfig config;
    private final OpenAiCompatibleClient llmClient;
    private final FirecrawlClient firecrawlClient;
    private final ExecutorService executor;
    private final Semaphore firecrawlSemaphore;

    private DeepResearchService(AppConfig config, OpenAiCompatibleClient llmClient, FirecrawlClient firecrawlClient) {
        this.config = config;
        this.llmClient = llmClient;
        this.firecrawlClient = firecrawlClient;

        // 递归任务里还会继续提交子任务，所以这里使用 cached pool，再用 Semaphore 控制搜索并发。
        this.executor = Executors.newCachedThreadPool();
        this.firecrawlSemaphore = new Semaphore(Math.max(1, config.firecrawlConcurrency()));
    }

    public static DeepResearchService create(AppConfig config) {
        OpenAiCompatibleClient llmClient = new OpenAiCompatibleClient(config);
        FirecrawlClient firecrawlClient = new FirecrawlClient(config);
        return new DeepResearchService(config, llmClient, firecrawlClient);
    }

    public List<String> generateFeedback(String query, int numQuestions) {
        String prompt = """
                Given the following query from the user, ask follow-up questions to clarify the research direction.
                Return no more than %d questions.

                Output ONLY JSON:
                {"questions":["question 1","question 2"]}

                Query:
                %s
                """.formatted(numQuestions, query);

        JsonNode json = llmClient.generateJson(systemPrompt(), prompt);
        return limit(JsonUtils.stringArray(json.path("questions")), numQuestions);
    }

    public ResearchResult deepResearch(String query, int breadth, int depth) {
        return deepResearch(query, breadth, depth, List.of(), List.of());
    }

    private ResearchResult deepResearch(
            String query,
            int breadth,
            int depth,
            List<String> learnings,
            List<String> visitedUrls
    ) {
        List<SerpQuery> serpQueries = generateSerpQueries(query, breadth, learnings);
        System.out.printf("生成 %d 个搜索 query：%s%n", serpQueries.size(), serpQueries);

        List<CompletableFuture<ResearchResult>> futures = serpQueries.stream()
                .map(serpQuery -> CompletableFuture.supplyAsync(
                        () -> runSingleQuery(serpQuery, breadth, depth, learnings, visitedUrls),
                        executor
                ))
                .toList();

        List<String> mergedLearnings = new ArrayList<>();
        List<String> mergedUrls = new ArrayList<>();
        for (CompletableFuture<ResearchResult> future : futures) {
            ResearchResult result = future.join();
            mergedLearnings.addAll(result.learnings());
            mergedUrls.addAll(result.visitedUrls());
        }
        return new ResearchResult(unique(mergedLearnings), unique(mergedUrls));
    }

    private ResearchResult runSingleQuery(
            SerpQuery serpQuery,
            int breadth,
            int depth,
            List<String> previousLearnings,
            List<String> previousUrls
    ) {
        try {
            List<SearchItem> searchItems = searchWithLimit(serpQuery.query());
            List<String> newUrls = searchItems.stream()
                    .map(SearchItem::url)
                    .filter(value -> value != null && !value.isBlank())
                    .toList();

            int newBreadth = Math.max(1, (int) Math.ceil(breadth / 2.0));
            int newDepth = depth - 1;
            ProcessedSearch processed = processSerpResult(serpQuery.query(), searchItems, 3, newBreadth);

            List<String> allLearnings = concat(previousLearnings, processed.learnings());
            List<String> allUrls = concat(previousUrls, newUrls);

            if (newDepth > 0) {
                String nextQuery = """
                        Previous research goal: %s

                        Follow-up research directions:
                        %s
                        """.formatted(serpQuery.researchGoal(), String.join("\n", processed.followUpQuestions())).trim();

                System.out.printf("继续深入：breadth=%d, depth=%d, query=%s%n", newBreadth, newDepth, serpQuery.query());
                return deepResearch(nextQuery, newBreadth, newDepth, allLearnings, allUrls);
            }

            return new ResearchResult(allLearnings, allUrls);
        } catch (Exception e) {
            System.err.printf("搜索失败：%s%n原因：%s%n", serpQuery.query(), e.getMessage());
            return new ResearchResult(List.of(), List.of());
        }
    }

    private List<SearchItem> searchWithLimit(String query) throws Exception {
        firecrawlSemaphore.acquire();
        try {
            return firecrawlClient.search(query);
        } finally {
            firecrawlSemaphore.release();
        }
    }

    private List<SerpQuery> generateSerpQueries(String query, int numQueries, List<String> learnings) {
        String previousLearningText = learnings.isEmpty()
                ? ""
                : "Here are learnings from previous research. Use them to generate more specific queries:\n"
                + String.join("\n", learnings);

        String prompt = """
                Given the following prompt from the user, generate SERP queries to research the topic.
                Return a maximum of %d queries. Make each query unique and not similar to each other.

                Output ONLY JSON:
                {
                  "queries": [
                    {"query": "SERP query", "researchGoal": "goal and next research directions"}
                  ]
                }

                User prompt:
                %s

                %s
                """.formatted(numQueries, query, previousLearningText);

        JsonNode json = llmClient.generateJson(systemPrompt(), trimPrompt(prompt, config.promptCharLimit()));
        List<SerpQuery> queries = new ArrayList<>();
        for (JsonNode item : json.path("queries")) {
            String q = item.path("query").asText("");
            String goal = item.path("researchGoal").asText("");
            if (!q.isBlank()) {
                queries.add(new SerpQuery(q, goal));
            }
        }
        return limit(uniqueSerpQueries(queries), numQueries);
    }

    private ProcessedSearch processSerpResult(
            String query,
            List<SearchItem> searchItems,
            int numLearnings,
            int numFollowUpQuestions
    ) {
        List<String> contents = searchItems.stream()
                .map(SearchItem::markdown)
                .filter(value -> value != null && !value.isBlank())
                .map(value -> trimPrompt(value, 25_000))
                .toList();

        System.out.printf("搜索完成：%s，抓到 %d 条 Markdown 内容%n", query, contents.size());

        String prompt = """
                Given the following contents from a SERP search for query "%s",
                generate learnings and follow-up questions.

                Rules:
                - Return a maximum of %d learnings.
                - Return a maximum of %d follow-up questions.
                - Each learning should be concise, unique, information-dense.
                - Include entities, metrics, dates, product names, company names when available.

                Output ONLY JSON:
                {
                  "learnings": ["learning 1"],
                  "followUpQuestions": ["question 1"]
                }

                Contents:
                %s
                """.formatted(query, numLearnings, numFollowUpQuestions, String.join("\n\n---\n\n", contents));

        JsonNode json = llmClient.generateJson(systemPrompt(), trimPrompt(prompt, config.promptCharLimit()));
        return new ProcessedSearch(
                limit(unique(JsonUtils.stringArray(json.path("learnings"))), numLearnings),
                limit(unique(JsonUtils.stringArray(json.path("followUpQuestions"))), numFollowUpQuestions)
        );
    }

    public String writeFinalReport(String prompt, List<String> learnings, List<String> visitedUrls) {
        String userPrompt = """
                Given the following prompt from the user, write a final report in Markdown using the learnings from research.
                Make it detailed, organized, and include all useful learnings.

                User prompt:
                %s

                Learnings:
                %s

                Output ONLY JSON:
                {"reportMarkdown":"# Report\\n..."}
                """.formatted(prompt, String.join("\n", learnings));

        JsonNode json = llmClient.generateJson(systemPrompt(), trimPrompt(userPrompt, config.promptCharLimit()));
        String report = json.path("reportMarkdown").asText("");
        String sources = "\n\n## Sources\n\n" + String.join("\n", visitedUrls.stream().map(url -> "- " + url).toList());
        return report + sources;
    }

    public String writeFinalAnswer(String prompt, List<String> learnings) {
        String userPrompt = """
                Given the following prompt from the user, write a final answer using the learnings from research.
                Keep it concise. If the prompt asks for a format, follow that format.

                User prompt:
                %s

                Learnings:
                %s

                Output ONLY JSON:
                {"exactAnswer":"short answer"}
                """.formatted(prompt, String.join("\n", learnings));

        JsonNode json = llmClient.generateJson(systemPrompt(), trimPrompt(userPrompt, config.promptCharLimit()));
        return json.path("exactAnswer").asText("");
    }

    private String systemPrompt() {
        return """
                You are an expert researcher. Today is %s.
                Be accurate, organized, proactive, and detailed.
                If the user asks about recent events, assume the topic may be after your knowledge cutoff and rely on retrieved sources.
                Value evidence and reasoning. Flag uncertainty clearly.
                """.formatted(Instant.now());
    }

    private static String trimPrompt(String value, int maxChars) {
        if (value == null || value.length() <= maxChars) {
            return value;
        }

        // 为了保持复刻版轻量，这里用字符数近似 token 预算；生产版可以换成 tokenizer。
        return value.substring(0, maxChars);
    }

    private static <T> List<T> limit(List<T> items, int limit) {
        if (items.size() <= limit) {
            return items;
        }
        return items.subList(0, limit);
    }

    private static <T> List<T> concat(List<T> left, List<T> right) {
        List<T> result = new ArrayList<>(left);
        result.addAll(right);
        return result;
    }

    private static List<String> unique(List<String> values) {
        Set<String> set = new LinkedHashSet<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                set.add(value.trim());
            }
        }
        return new ArrayList<>(set);
    }

    private static List<SerpQuery> uniqueSerpQueries(List<SerpQuery> values) {
        Set<String> seen = new LinkedHashSet<>();
        List<SerpQuery> result = new ArrayList<>();
        for (SerpQuery value : values) {
            if (seen.add(value.query())) {
                result.add(value);
            }
        }
        return result;
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
