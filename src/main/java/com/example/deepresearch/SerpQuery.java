package com.example.deepresearch;

/**
 * 模型为当前研究目标生成的一条搜索 query。
 */
public record SerpQuery(String query, String researchGoal) {
}
