package com.normalassistant.document.parser;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;

class DocxParserTest {

    private final DocxParser parser = new DocxParser();

    @Test
    void shouldParseHeadingsParagraphsAndTables() throws Exception {
        byte[] bytes;
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XWPFParagraph h1 = doc.createParagraph();
            h1.setStyle("Heading1");
            h1.createRun().setText("用户手册");

            XWPFParagraph p1 = doc.createParagraph();
            p1.createRun().setText("这是概述段落。");

            XWPFParagraph h2 = doc.createParagraph();
            h2.setStyle("Heading2");
            h2.createRun().setText("安装步骤");

            XWPFParagraph p2 = doc.createParagraph();
            p2.createRun().setText("第一步：启动服务。");

            XWPFTable table = doc.createTable(2, 2);
            table.getRow(0).getCell(0).setText("参数");
            table.getRow(0).getCell(1).setText("说明");
            table.getRow(1).getCell(0).setText("port");
            table.getRow(1).getCell(1).setText("服务端口");

            doc.write(out);
            bytes = out.toByteArray();
        }

        ParsedDocument parsed = parser.parse(new ByteArrayInputStream(bytes), "manual.docx");
        List<DocumentBlock> blocks = parsed.blocks();

        assertThat(blocks).extracting(DocumentBlock::type).contains(
                BlockType.HEADING, BlockType.PARAGRAPH, BlockType.TABLE);
        assertThat(blocks).extracting(DocumentBlock::text).contains(
                "用户手册", "这是概述段落。", "安装步骤", "第一步：启动服务。", "参数 | 说明\nport | 服务端口");

        DocumentBlock intro = blocks.stream()
                .filter(b -> b.text().equals("这是概述段落。")).findFirst().orElseThrow();
        assertThat(intro.headingPath()).isEqualTo("用户手册");

        DocumentBlock step = blocks.stream()
                .filter(b -> b.text().equals("第一步：启动服务。")).findFirst().orElseThrow();
        assertThat(step.headingPath()).isEqualTo("用户手册 > 安装步骤");

        DocumentBlock table = blocks.stream()
                .filter(b -> b.type() == BlockType.TABLE).findFirst().orElseThrow();
        assertThat(table.headingPath()).isEqualTo("用户手册 > 安装步骤");
        assertThat(parsed.charCount()).isPositive();
    }
}
