package com.normalassistant.document.parser;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

/** docx 解析器：按正文顺序提取段落、标题与表格，标题样式维护 headingPath。 */
@Component
public class DocxParser implements DocumentParser {

    private static final Pattern HEADING_PATTERN =
            Pattern.compile("(?i)^(?:heading|标题)\\s*([1-6])$");
    private static final Pattern HEADING_ID_PATTERN =
            Pattern.compile("(?i)^heading([1-6])$");

    @Override
    public String fileType() {
        return "docx";
    }

    @Override
    public ParsedDocument parse(InputStream inputStream, String filename) {
        try (XWPFDocument document = new XWPFDocument(inputStream)) {
            List<DocumentBlock> blocks = new ArrayList<>();
            String[] headings = new String[6];
            int index = 1;

            for (IBodyElement element : document.getBodyElements()) {
                if (element instanceof XWPFParagraph paragraph) {
                    String text = paragraph.getText();
                    if (text == null || text.isBlank()) {
                        continue;
                    }
                    String cleaned = text.strip();
                    int headingLevel = headingLevel(paragraph);
                    if (headingLevel > 0) {
                        headings[headingLevel - 1] = cleaned;
                        for (int i = headingLevel; i < 6; i++) {
                            headings[i] = null;
                        }
                        blocks.add(new DocumentBlock(
                                index++, BlockType.HEADING, cleaned, buildHeadingPath(headings)));
                    } else {
                        blocks.add(new DocumentBlock(
                                index++, BlockType.PARAGRAPH, cleaned, buildHeadingPath(headings)));
                    }
                } else if (element instanceof XWPFTable table) {
                    String tableText = renderTable(table);
                    if (!tableText.isBlank()) {
                        blocks.add(new DocumentBlock(
                                index++, BlockType.TABLE, tableText, buildHeadingPath(headings)));
                    }
                }
            }
            return new ParsedDocument(blocks, PlainTextParser.countChars(blocks));
        } catch (IOException | RuntimeException ex) {
            throw new DocumentParseException("读取 docx 文档失败: " + filename, ex);
        }
    }

    private static int headingLevel(XWPFParagraph paragraph) {
        String style = paragraph.getStyle();
        if (style == null || style.isBlank()) {
            style = paragraph.getStyleID();
        }
        if (style == null || style.isBlank()) {
            return 0;
        }
        String normalized = style.strip();
        Matcher matcher = HEADING_PATTERN.matcher(normalized);
        if (matcher.matches()) {
            return Integer.parseInt(matcher.group(1));
        }
        matcher = HEADING_ID_PATTERN.matcher(normalized);
        if (matcher.matches()) {
            return Integer.parseInt(matcher.group(1));
        }
        return 0;
    }

    private static String renderTable(XWPFTable table) {
        List<String> rows = new ArrayList<>();
        for (XWPFTableRow row : table.getRows()) {
            List<String> cells = new ArrayList<>();
            for (XWPFTableCell cell : row.getTableCells()) {
                String text = cell.getText() == null
                        ? ""
                        : cell.getText().replaceAll("\\s+", " ").strip();
                cells.add(text);
            }
            String joined = String.join(" | ", cells).strip();
            if (!joined.isBlank()) {
                rows.add(joined);
            }
        }
        return String.join("\n", rows);
    }

    private static String buildHeadingPath(String[] headings) {
        List<String> parts = new ArrayList<>();
        for (String heading : headings) {
            if (heading != null && !heading.isBlank()) {
                parts.add(heading);
            }
        }
        return parts.isEmpty() ? null : String.join(" > ", parts);
    }
}
