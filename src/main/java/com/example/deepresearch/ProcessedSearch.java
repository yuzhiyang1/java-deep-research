package com.example.deepresearch;

import java.util.List;

/**
 * 单次搜索结果被模型提炼后的结构化结果。
 */
public record ProcessedSearch(List<String> learnings, List<String> followUpQuestions) {
}
