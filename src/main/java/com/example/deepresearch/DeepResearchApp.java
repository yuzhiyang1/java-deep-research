package com.example.deepresearch;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

/**
 * CLI 入口，对应原项目的 src/run.ts。
 */
public final class DeepResearchApp {
    private DeepResearchApp() {
    }

    public static void main(String[] args) throws Exception {
        AppConfig config = AppConfig.fromEnv();
        CliOptions options = CliOptions.parse(args);

        try (Scanner scanner = new Scanner(System.in);
             DeepResearchService service = DeepResearchService.create(config)) {
            config.requireRuntimeKeys();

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

            System.out.println("\nLearnings:");
            result.learnings().forEach(learning -> System.out.println("- " + learning));
            System.out.printf("%nVisited URLs (%d):%n", result.visitedUrls().size());
            result.visitedUrls().forEach(url -> System.out.println("- " + url));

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
