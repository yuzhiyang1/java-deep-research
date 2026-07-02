# Java Deep Research

这是一个用 Java 17 快速复刻 `dzhng/deep-research/src` 核心思路的小项目。

它保留原项目的主链路：

1. 根据用户问题生成多个 SERP 查询。
2. 用 Firecrawl 搜索并抓取网页 Markdown。
3. 从搜索结果里提炼 `learnings` 和后续研究问题。
4. 根据 `breadth` / `depth` 递归深入。
5. 生成 `report.md` 或 `answer.md`。

## 环境变量

PowerShell 示例：

```powershell
$env:OPENAI_KEY="你的 OpenAI 或兼容接口 Key"
$env:OPENAI_MODEL="gpt-4o-mini"
$env:OPENAI_ENDPOINT="https://api.openai.com/v1"

$env:FIRECRAWL_KEY="你的 Firecrawl Key"
$env:FIRECRAWL_BASE_URL="https://api.firecrawl.dev/v2"
$env:FIRECRAWL_CONCURRENCY="2"
```

如果你用 OpenRouter、硅基流动、本地 OpenAI-compatible 服务，也可以把 `OPENAI_ENDPOINT` 和 `OPENAI_MODEL` 换掉。

## 运行

交互式运行：

```powershell
cd D:\workspace\java-deep-research
mvn -q exec:java
```

直接传参运行：

```powershell
mvn -q exec:java -Dexec.args='--query "Java Agent 框架有哪些" --breadth 3 --depth 2 --mode report'
```

跳过追问：

```powershell
mvn -q exec:java -Dexec.args='--query "PocketFlow 的学习价值" --breadth 3 --depth 1 --mode report --no-feedback'
```

只要简短答案：

```powershell
mvn -q exec:java -Dexec.args='--query "谁赢得了 2024 年诺贝尔物理学奖？" --mode answer --breadth 2 --depth 1'
```

## 和原 TypeScript 版本的对应关系

- `DeepResearchService#generateSerpQueries` 对应原项目 `generateSerpQueries`
- `DeepResearchService#processSerpResult` 对应原项目 `processSerpResult`
- `DeepResearchService#deepResearch` 对应原项目 `deepResearch`
- `DeepResearchService#writeFinalReport` 对应原项目 `writeFinalReport`
- `DeepResearchApp` 对应原项目 `run.ts`
- `OpenAiCompatibleClient` 对应原项目 `ai/providers.ts` 中的模型调用层
- `FirecrawlClient` 对应原项目里的 `FirecrawlApp.search`

## 验证

```powershell
mvn test
```

注意：测试只覆盖本地 JSON 解析等纯逻辑，不会真实调用 OpenAI / Firecrawl。
