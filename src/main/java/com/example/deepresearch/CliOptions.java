package com.example.deepresearch;

/**
 * 极简命令行参数解析，避免为了 demo 引入额外 CLI 框架。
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
                case "--query" -> query = nextArg(args, ++i, "--query");
                case "--breadth" -> breadth = parseInt(nextArg(args, ++i, "--breadth"), 0);
                case "--depth" -> depth = parseInt(nextArg(args, ++i, "--depth"), 0);
                case "--mode" -> mode = nextArg(args, ++i, "--mode");
                case "--no-feedback" -> noFeedback = true;
                default -> {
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
