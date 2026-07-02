package com.example.deepresearch;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

/**
 * 命令行入口。
 *
 * <p>这个类只处理“和用户交互”以及“读写文件”，真正的研究流程放在
 * DeepResearchService 里，方便单独阅读和测试。</p>
 */
public final class DeepResearchApp {
    private DeepResearchApp() {
    }

    public static void main(String[] args) throws Exception {
        // 先解析配置和命令行参数；如果参数缺失，再走交互式输入。
        AppConfig config = AppConfig.fromEnv();
        CliOptions options = CliOptions.parse(args);

        try (Scanner scanner = new Scanner(System.in);
             DeepResearchService service = DeepResearchService.create(config)) {
            config.requireRuntimeKeys();

            // query 是整条研究链路的起点，可以来自 --query，也可以现场输入。
            String initialQuery = options.query();
            if (initialQuery == null || initialQuery.isBlank()) {
                initialQuery = ask(scanner, "你想研究什么？");
            }

            int breadth = options.breadth() > 0
                    ? options.breadth()
                    : askInt(scanner, "研究广度 breadth（建议 2-10，默认 4）：", 4);
            int depth = options.depth() > 0
                    ? options.depth()
                    : askInt(scanner, "研究深度 depth（建议 1-5，默认 2）：", 2);

            String mode = options.mode() == null
                    ? ask(scanner, "生成长报告还是简短答案？(report/answer，默认 report)：")
                    : options.mode();
            boolean reportMode = !"answer".equalsIgnoreCase(mode);

            // 长报告模式默认先追问几句，帮助模型缩小研究范围。
            String combinedQuery = initialQuery;
            if (reportMode && !options.noFeedback()) {
                System.out.println("\n正在生成追问，用来收窄研究方向...");
                List<String> followUpQuestions = service.generateFeedback(initialQuery, 3);
                List<String> answers = new ArrayList<>();
                for (String question : followUpQuestions) {
                    answers.add(ask(scanner, "\n" + question + "\n你的回答："));
                }
                combinedQuery = combineQuery(initialQuery, followUpQuestions, answers);
            }

            System.out.printf("%n开始研究：breadth=%d, depth=%d, mode=%s%n", breadth, depth, reportMode ? "report" : "answer");
            ResearchResult result = service.deepResearch(combinedQuery, breadth, depth);

            // 控制台打印中间结果，便于观察研究过程是否跑偏。
            System.out.println("\nLearnings:");
            result.learnings().forEach(learning -> System.out.println("- " + learning));
            System.out.printf("%nVisited URLs (%d):%n", result.visitedUrls().size());
            result.visitedUrls().forEach(url -> System.out.println("- " + url));

            // 最终产物只写到当前工作目录，避免覆盖用户指定目录外的文件。
            if (reportMode) {
                String report = service.writeFinalReport(combinedQuery, result.learnings(), result.visitedUrls());
                Path output = Path.of("report.md");
                Files.writeString(output, report);
                System.out.println("\n报告已写入：" + output.toAbsolutePath());
            } else {
                String answer = service.writeFinalAnswer(combinedQuery, result.learnings());
                Path output = Path.of("answer.md");
                Files.writeString(output, answer);
                System.out.println("\n答案已写入：" + output.toAbsolutePath());
                System.out.println(answer);
            }
        }
    }

    private static String ask(Scanner scanner, String prompt) {
        // 保持所有交互入口一致，后面换成 GUI 或 Web 时也更容易替换。
        System.out.print(prompt + " ");
        return scanner.nextLine().trim();
    }

    private static int askInt(Scanner scanner, String prompt, int defaultValue) {
        String value = ask(scanner, prompt);
        if (value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }

    private static String combineQuery(String initialQuery, List<String> questions, List<String> answers) {
        // 把用户回答合并回研究 prompt，让后续搜索 query 更贴近真实意图。
        StringBuilder builder = new StringBuilder();
        builder.append("Initial Query: ").append(initialQuery).append("\n\n");
        builder.append("Follow-up Questions and Answers:\n");
        for (int i = 0; i < questions.size(); i++) {
            builder.append("Q: ").append(questions.get(i)).append('\n');
            builder.append("A: ").append(i < answers.size() ? answers.get(i) : "").append("\n\n");
        }
        return builder.toString();
    }
}
