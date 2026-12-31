package com.normalassistant.document.parser;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

/** 纯文本解析器：按空行拆成段落块。 */
@Component
public class PlainTextParser implements DocumentParser {

    @Override
    public String fileType() {
        return "txt";
    }

    @Override
    public ParsedDocument parse(InputStream inputStream, String filename) {
        try {
            String text = TextDecoding.normalizeNewlines(TextDecoding.decode(inputStream.readAllBytes()));
            List<DocumentBlock> blocks = new ArrayList<>();
            int index = 1;
            for (String paragraph : text.split("\\n\\s*\\n")) {
                String cleaned = paragraph.strip();
                if (cleaned.isEmpty()) {
                    continue;
                }
                blocks.add(new DocumentBlock(index++, BlockType.PARAGRAPH, cleaned, null));
            }
            return new ParsedDocument(blocks, countChars(blocks));
        } catch (IOException ex) {
            throw new DocumentParseException("读取 txt 文档失败: " + filename, ex);
        }
    }

    static int countChars(List<DocumentBlock> blocks) {
        int chars = 0;
        for (DocumentBlock block : blocks) {
            chars += block.text().length();
        }
        return chars;
    }
}
