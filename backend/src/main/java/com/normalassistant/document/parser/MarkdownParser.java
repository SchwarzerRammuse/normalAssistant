package com.normalassistant.document.parser;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import org.commonmark.ext.gfm.tables.TableBlock;
import org.commonmark.ext.gfm.tables.TableBody;
import org.commonmark.ext.gfm.tables.TableCell;
import org.commonmark.ext.gfm.tables.TableHead;
import org.commonmark.ext.gfm.tables.TableRow;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.BlockQuote;
import org.commonmark.node.BulletList;
import org.commonmark.node.Code;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HardLineBreak;
import org.commonmark.node.Heading;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.ListItem;
import org.commonmark.node.Node;
import org.commonmark.node.OrderedList;
import org.commonmark.node.Paragraph;
import org.commonmark.node.SoftLineBreak;
import org.commonmark.node.Text;
import org.commonmark.node.ThematicBreak;
import org.commonmark.parser.Parser;
import org.springframework.stereotype.Component;

/** Markdown 解析器：按标题层级维护 headingPath，保留段落、列表、代码块、表格与引用。 */
@Component
public class MarkdownParser implements DocumentParser {

    private static final Parser PARSER = Parser.builder()
            .extensions(List.of(TablesExtension.create()))
            .build();

    @Override
    public String fileType() {
        return "md";
    }

    @Override
    public ParsedDocument parse(InputStream inputStream, String filename) {
        try {
            String text = TextDecoding.normalizeNewlines(TextDecoding.decode(inputStream.readAllBytes()));
            Node document = PARSER.parse(text);
            List<DocumentBlock> blocks = new ArrayList<>();
            String[] headings = new String[6];
            int[] nextIndex = {1};

            for (Node node = document.getFirstChild(); node != null; node = node.getNext()) {
                handleTopLevel(node, headings, blocks, nextIndex);
            }
            return new ParsedDocument(blocks, PlainTextParser.countChars(blocks));
        } catch (IOException ex) {
            throw new DocumentParseException("读取 md 文档失败: " + filename, ex);
        }
    }

    private void handleTopLevel(Node node, String[] headings, List<DocumentBlock> blocks, int[] nextIndex) {
        if (node instanceof Heading heading) {
            String title = extractInline(heading).strip();
            if (title.isEmpty()) {
                return;
            }
            int level = Math.max(1, Math.min(6, heading.getLevel()));
            headings[level - 1] = title;
            for (int i = level; i < 6; i++) {
                headings[i] = null;
            }
            blocks.add(new DocumentBlock(nextIndex[0]++, BlockType.HEADING, title, buildHeadingPath(headings)));
        } else if (node instanceof Paragraph paragraph) {
            emitParagraph(paragraph, headings, blocks, nextIndex, BlockType.PARAGRAPH, null);
        } else if (node instanceof FencedCodeBlock code) {
            emitTextBlock(code.getLiteral(), headings, blocks, nextIndex, BlockType.CODE);
        } else if (node instanceof IndentedCodeBlock code) {
            emitTextBlock(code.getLiteral(), headings, blocks, nextIndex, BlockType.CODE);
        } else if (node instanceof BulletList list) {
            emitList(list, headings, blocks, nextIndex, false);
        } else if (node instanceof OrderedList list) {
            emitList(list, headings, blocks, nextIndex, true);
        } else if (node instanceof TableBlock table) {
            emitTable(table, headings, blocks, nextIndex);
        } else if (node instanceof BlockQuote quote) {
            emitQuote(quote, headings, blocks, nextIndex);
        } else if (node instanceof HtmlBlock html) {
            emitTextBlock(html.getLiteral(), headings, blocks, nextIndex, BlockType.PARAGRAPH);
        } else if (node instanceof ThematicBreak) {
            // 分隔线不产生内容块
        } else {
            // 未知块兜底：提取可读文本
            String fallback = extractInline(node).strip();
            if (!fallback.isEmpty()) {
                blocks.add(new DocumentBlock(
                        nextIndex[0]++, BlockType.PARAGRAPH, fallback, buildHeadingPath(headings)));
            }
        }
    }

    private void emitParagraph(
            Node container,
            String[] headings,
            List<DocumentBlock> blocks,
            int[] nextIndex,
            BlockType type,
            String prefix) {
        String content = extractInline(container).strip();
        if (content.isEmpty()) {
            return;
        }
        blocks.add(new DocumentBlock(
                nextIndex[0]++, type, prefix == null ? content : prefix + content, buildHeadingPath(headings)));
    }

    private void emitTextBlock(
            String raw,
            String[] headings,
            List<DocumentBlock> blocks,
            int[] nextIndex,
            BlockType type) {
        if (raw == null) {
            return;
        }
        String content = raw.strip();
        if (content.isEmpty()) {
            return;
        }
        blocks.add(new DocumentBlock(nextIndex[0]++, type, content, buildHeadingPath(headings)));
    }

    private void emitList(
            Node list,
            String[] headings,
            List<DocumentBlock> blocks,
            int[] nextIndex,
            boolean ordered) {
        int order = 1;
        for (Node itemNode = list.getFirstChild(); itemNode != null; itemNode = itemNode.getNext()) {
            if (!(itemNode instanceof ListItem item)) {
                continue;
            }
            String prefix = ordered ? (order++) + ". " : "- ";
            for (Node child = item.getFirstChild(); child != null; child = child.getNext()) {
                if (child instanceof Paragraph p) {
                    emitParagraph(p, headings, blocks, nextIndex, BlockType.LIST_ITEM, prefix);
                } else if (child instanceof BulletList nested) {
                    emitList(nested, headings, blocks, nextIndex, false);
                } else if (child instanceof OrderedList nested) {
                    emitList(nested, headings, blocks, nextIndex, true);
                } else {
                    String text = extractInline(child).strip();
                    if (!text.isEmpty()) {
                        blocks.add(new DocumentBlock(
                                nextIndex[0]++, BlockType.LIST_ITEM, prefix + text, buildHeadingPath(headings)));
                    }
                }
            }
        }
    }

    private void emitTable(TableBlock table, String[] headings, List<DocumentBlock> blocks, int[] nextIndex) {
        List<String> rows = new ArrayList<>();
        collectTableRows(table, rows);
        if (rows.isEmpty()) {
            return;
        }
        blocks.add(new DocumentBlock(
                nextIndex[0]++, BlockType.TABLE, String.join("\n", rows), buildHeadingPath(headings)));
    }

    private void collectTableRows(Node node, List<String> rows) {
        if (node instanceof TableHead || node instanceof TableBody) {
            for (Node child = node.getFirstChild(); child != null; child = child.getNext()) {
                collectTableRows(child, rows);
            }
            return;
        }
        if (node instanceof TableRow row) {
            List<String> cells = new ArrayList<>();
            for (Node cellNode = row.getFirstChild(); cellNode != null; cellNode = cellNode.getNext()) {
                if (cellNode instanceof TableCell cell) {
                    cells.add(extractInline(cell).replace('\n', ' ').strip());
                }
            }
            String joined = String.join(" | ", cells).strip();
            if (!joined.isBlank() && !joined.chars().allMatch(ch -> ch == '|')) {
                rows.add(joined);
            }
            return;
        }
        for (Node child = node.getFirstChild(); child != null; child = child.getNext()) {
            collectTableRows(child, rows);
        }
    }

    private void emitQuote(BlockQuote quote, String[] headings, List<DocumentBlock> blocks, int[] nextIndex) {
        List<String> lines = new ArrayList<>();
        collectQuoteLines(quote, lines);
        if (lines.isEmpty()) {
            return;
        }
        blocks.add(new DocumentBlock(
                nextIndex[0]++,
                BlockType.QUOTE,
                String.join("\n", lines),
                buildHeadingPath(headings)));
    }

    private void collectQuoteLines(Node node, List<String> lines) {
        for (Node child = node.getFirstChild(); child != null; child = child.getNext()) {
            if (child instanceof Paragraph paragraph) {
                String text = extractInline(paragraph).strip();
                if (!text.isEmpty()) {
                    lines.add(text);
                }
            } else if (child instanceof BlockQuote nested) {
                collectQuoteLines(nested, lines);
            }
        }
    }

    private static String extractInline(Node node) {
        StringBuilder sb = new StringBuilder();
        appendInline(node, sb);
        return sb.toString();
    }

    private static void appendInline(Node node, StringBuilder sb) {
        for (Node child = node.getFirstChild(); child != null; child = child.getNext()) {
            if (child instanceof Text text) {
                sb.append(text.getLiteral());
            } else if (child instanceof Code code) {
                sb.append(code.getLiteral());
            } else if (child instanceof SoftLineBreak) {
                sb.append(' ');
            } else if (child instanceof HardLineBreak) {
                sb.append('\n');
            } else {
                appendInline(child, sb);
            }
        }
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
