package com.example.deepresearch;

/**
 * Firecrawl 返回的一条搜索结果。
 */
public record SearchItem(String url, String title, String markdown) {
}
