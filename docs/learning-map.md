# Deep Research 学习导图

这个项目不是生产级框架，而是为了帮助你快速理解 `dzhng/deep-research/src` 的核心设计。

## 先看这 4 个方法

1. `DeepResearchService#generateSerpQueries`
   - 输入：用户问题、breadth、已有 learnings
   - 输出：多个搜索 query 和每个 query 的研究目标
   - 对应原项目：`generateSerpQueries`

2. `DeepResearchService#processSerpResult`
   - 输入：一个搜索 query 和 Firecrawl 返回的网页 Markdown
   - 输出：本轮 learnings 和 follow-up questions
   - 对应原项目：`processSerpResult`

3. `DeepResearchService#deepResearch`
   - 输入：query、breadth、depth
   - 行为：并发搜索当前层；如果 depth 还没到 0，就用 follow-up questions 继续递归
   - 对应原项目：`deepResearch`

4. `DeepResearchService#writeFinalReport`
   - 输入：原始 prompt、所有 learnings、访问过的 URL
   - 输出：Markdown 报告
   - 对应原项目：`writeFinalReport`

## 核心流程

```mermaid
flowchart TD
    A["用户问题"] --> B["生成 SERP queries"]
    B --> C["Firecrawl 搜索并抓 Markdown"]
    C --> D["LLM 提炼 learnings 和 follow-up questions"]
    D --> E{"depth > 0 ?"}
    E -->|是| F["用 follow-up questions 组成下一轮 query"]
    F --> B
    E -->|否| G["汇总 learnings 和 sources"]
    G --> H["生成 report.md / answer.md"]
```

## 为什么不用复杂框架

原项目的学习价值就在于“小而完整”：没有 LangChain/LangGraph 这类框架，只有搜索、抓取、LLM 结构化提取、递归控制。

Java 版本也保持这个方向：

- HTTP：使用 JDK 17 自带 `HttpClient`
- JSON：只引入 Jackson
- 并发：使用 `CompletableFuture` + `Semaphore`
- CLI：自己写极简参数解析

## 推荐改造练习

1. 给每条 learning 绑定来源 URL。
2. 给 Firecrawl 和 LLM 调用加缓存。
3. 把 `report.md` 输出成带引用编号的格式。
4. 把 `DeepResearchService` 拆成更细的节点，改成 PocketFlow 风格。
5. 给真实 API 调用加集成测试开关，例如 `-DrunIntegrationTests=true`。
