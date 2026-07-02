package com.example.deepresearch;

/**
 * 命令行参数。
 *
 * <p>这里手写一个很小的解析器，方便学习时直接看到参数如何进入程序。
 * 如果以后要做成正式工具，可以替换成 picocli 等成熟 CLI 框架。</p>
 */
public record CliOptions(String query, int breadth, int depth, String mode, boolean noFeedback) {
    public static CliOptions parse(String[] args) {
        String query = null;
        int breadth = 0;
        int depth = 0;
        String mode = null;
        boolean noFeedback = false;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                // 每个带值参数都会消耗下一个 argv。
                case "--query" -> query = nextArg(args, ++i, "--query");
                case "--breadth" -> breadth = parseInt(nextArg(args, ++i, "--breadth"), 0);
                case "--depth" -> depth = parseInt(nextArg(args, ++i, "--depth"), 0);
                case "--mode" -> mode = nextArg(args, ++i, "--mode");
                case "--no-feedback" -> noFeedback = true;
                default -> {
                    // 允许把第一个非 -- 参数当作 query，便于快速试运行。
                    if (query == null && !arg.startsWith("--")) {
                        query = arg;
                    }
                }
            }
        }

        return new CliOptions(query, breadth, depth, mode, noFeedback);
    }

    private static String nextArg(String[] args, int index, String optionName) {
        if (index >= args.length) {
            throw new IllegalArgumentException(optionName + " 后面缺少参数值。");
        }
        return args[index];
    }

    private static int parseInt(String value, int defaultValue) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }
}
