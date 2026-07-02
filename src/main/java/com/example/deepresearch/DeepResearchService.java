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
 * Deep Research 核心流程。
 *
 * <p>这个服务负责把一个大问题拆成搜索 query，调用 Firecrawl 获取网页内容，
 * 再让大模型提炼 learnings 和下一轮研究方向。depth 控制递归层数，
 * breadth 控制每一层的搜索广度。</p>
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
        // 开场追问用于补齐用户意图，尤其适合报告类任务。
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
        // 对外入口不暴露历史 learnings / urls，首次调用从空列表开始。
        return deepResearch(query, breadth, depth, List.of(), List.of());
    }

    private ResearchResult deepResearch(
            String query,
            int breadth,
            int depth,
            List<String> learnings,
            List<String> visitedUrls
    ) {
        // 1. 先让模型把当前研究目标拆成多个搜索 query。
        List<SerpQuery> serpQueries = generateSerpQueries(query, breadth, learnings);
        System.out.printf("生成 %d 个搜索 query：%s%n", serpQueries.size(), serpQueries);

        // 2. 同一层的 query 可以并行处理，提升整体速度。
        List<CompletableFuture<ResearchResult>> futures = serpQueries.stream()
                .map(serpQuery -> CompletableFuture.supplyAsync(
                        () -> runSingleQuery(serpQuery, breadth, depth, learnings, visitedUrls),
                        executor
                ))
                .toList();

        // 3. 每条分支可能继续递归，最终把所有分支结果去重合并。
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
            // 当前分支：搜索网页 -> 提炼信息 -> 视 depth 决定是否继续深入。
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
                // 下一轮不再重复原始问题，而是沿着当前 query 的研究目标和新问题继续深入。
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
            // 单个 query 失败不让整个研究中断，其他分支仍然可以给出结果。
            System.err.printf("搜索失败：%s%n原因：%s%n", serpQuery.query(), e.getMessage());
            return new ResearchResult(List.of(), List.of());
        }
    }

    private List<SearchItem> searchWithLimit(String query) throws Exception {
        // Firecrawl 是外部服务，用 Semaphore 控制并发，避免触发限流。
        firecrawlSemaphore.acquire();
        try {
            return firecrawlClient.search(query);
        } finally {
            firecrawlSemaphore.release();
        }
    }

    private List<SerpQuery> generateSerpQueries(String query, int numQueries, List<String> learnings) {
        // 如果已经有上一轮发现，就让模型基于已有信息生成更具体的搜索词。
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
        // 模型输出必须经过解析和过滤，避免空 query 进入搜索环节。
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
        // Firecrawl 返回的 Markdown 可能很长，先按单篇内容做截断。
        List<String> contents = searchItems.stream()
                .map(SearchItem::markdown)
                .filter(value -> value != null && !value.isBlank())
                .map(value -> trimPrompt(value, 25_000))
                .toList();

        System.out.printf("搜索完成：%s，抓到 %d 条 Markdown 内容%n", query, contents.size());

        // 本步骤只做“提炼”，不直接写报告；这样 learnings 可以继续喂给下一轮搜索。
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
        // 报告生成放在最后一次性完成，避免早期不完整结论污染最终结构。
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
        // answer 模式适合事实问答或选择题，只保留非常短的最终答案。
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
        // system prompt 定义研究员角色，并把当前时间传给模型，减少时效性问题。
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

        // 为了保持实现轻量，这里用字符数近似 token 预算；生产版可以换成 tokenizer。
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
        // LinkedHashSet 既去重，也保留首次出现顺序，最终报告更稳定。
        Set<String> set = new LinkedHashSet<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                set.add(value.trim());
            }
        }
        return new ArrayList<>(set);
    }

    private static List<SerpQuery> uniqueSerpQueries(List<SerpQuery> values) {
        // 搜索 query 去重以 query 文本为准，researchGoal 不参与判重。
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
