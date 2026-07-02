package com.example.deepresearch;

import java.util.List;

/**
 * 一轮或多轮研究最终聚合出的结果。
 */
public record ResearchResult(List<String> learnings, List<String> visitedUrls) {
}
