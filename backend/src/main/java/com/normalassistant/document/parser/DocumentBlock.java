package com.normalassistant.document.parser;

/**
 * 解析出的统一文档块。
 *
 * @param index       块序号，从 1 开始
 * @param type        块类型
 * @param text        块文本（已做基本清理）
 * @param headingPath 所属章节路径，如 "第2章 > 安装"，无章节时为 null
 */
public record DocumentBlock(int index, BlockType type, String text, String headingPath) {
}
