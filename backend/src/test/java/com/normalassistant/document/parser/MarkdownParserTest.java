package com.normalassistant.document.parser;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

class MarkdownParserTest {

    private final MarkdownParser parser = new MarkdownParser();

    @Test
    void shouldParseHeadingsParagraphsListsCodeAndTablesWithHeadingPath() {
        String md = """
                # 第一章 安装

                这是安装说明的第一段。

                ## 1.1 环境要求

                - JDK 21
                - Maven 3.9

                ```bash
                mvn -version
                ```

                | 组件 | 版本 |
                | --- | --- |
                | MySQL | 5.7 |

                > 注意：先启动数据库。

                ### 1.1.1 细节

                最后一段。
                """;
        ParsedDocument doc = parser.parse(
                new ByteArrayInputStream(md.getBytes(StandardCharsets.UTF_8)), "guide.md");
        List<DocumentBlock> blocks = doc.blocks();

        assertThat(blocks).extracting(DocumentBlock::type).contains(
                BlockType.HEADING, BlockType.PARAGRAPH, BlockType.LIST_ITEM,
                BlockType.CODE, BlockType.TABLE, BlockType.QUOTE);
        assertThat(blocks).extracting(DocumentBlock::text).contains(
                "第一章 安装",
                "这是安装说明的第一段。",
                "- JDK 21",
                "- Maven 3.9",
                "mvn -version",
                "注意：先启动数据库。",
                "最后一段。");
        assertThat(blocks).anyMatch(b -> b.type() == BlockType.TABLE && b.text().contains("MySQL | 5.7"));

        DocumentBlock intro = blocks.stream()
                .filter(b -> b.text().equals("这是安装说明的第一段。"))
                .findFirst().orElseThrow();
        assertThat(intro.headingPath()).isEqualTo("第一章 安装");

        DocumentBlock list = blocks.stream()
                .filter(b -> b.text().equals("- JDK 21"))
                .findFirst().orElseThrow();
        assertThat(list.headingPath()).isEqualTo("第一章 安装 > 1.1 环境要求");

        DocumentBlock last = blocks.stream()
                .filter(b -> b.text().equals("最后一段。"))
                .findFirst().orElseThrow();
        assertThat(last.headingPath()).isEqualTo("第一章 安装 > 1.1 环境要求 > 1.1.1 细节");
    }

    @Test
    void shouldResetLowerHeadingWhenSameLevelAppears() {
        String md = "# A\n\ntext a\n\n## B\n\ntext b\n\n## C\n\ntext c";
        ParsedDocument doc = parser.parse(
                new ByteArrayInputStream(md.getBytes(StandardCharsets.UTF_8)), "headings.md");
        DocumentBlock textC = doc.blocks().stream()
                .filter(b -> b.text().equals("text c")).findFirst().orElseThrow();
        assertThat(textC.headingPath()).isEqualTo("A > C");
    }
}
