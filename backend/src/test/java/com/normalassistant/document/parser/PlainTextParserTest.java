package com.normalassistant.document.parser;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

class PlainTextParserTest {

    private final PlainTextParser parser = new PlainTextParser();

    @Test
    void shouldSplitParagraphsAndNormalizeNewlines() {
        String text = "第一段第一行\r\n第一段第二行\r\n\r\n  第二段  \n\n\n第三段";
        ParsedDocument doc = parser.parse(
                new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), "sample.txt");

        List<DocumentBlock> blocks = doc.blocks();
        assertThat(blocks).hasSize(3);
        assertThat(blocks.get(0).index()).isEqualTo(1);
        assertThat(blocks.get(0).type()).isEqualTo(BlockType.PARAGRAPH);
        assertThat(blocks.get(0).text()).isEqualTo("第一段第一行\n第一段第二行");
        assertThat(blocks.get(0).headingPath()).isNull();
        assertThat(blocks.get(1).text()).isEqualTo("第二段");
        assertThat(blocks.get(2).text()).isEqualTo("第三段");
        assertThat(doc.charCount()).isPositive();
    }

    @Test
    void shouldDecodeUtf8BomAndFallbackToGb18030() {
        byte[] bomText = ("\uFEFF你好，世界").getBytes(StandardCharsets.UTF_8);
        ParsedDocument bomDoc = parser.parse(new ByteArrayInputStream(bomText), "bom.txt");
        assertThat(bomDoc.blocks()).hasSize(1);
        assertThat(bomDoc.blocks().get(0).text()).isEqualTo("你好，世界");

        byte[] gbk = "中文编码测试".getBytes(Charset.forName("GB18030"));
        ParsedDocument gbkDoc = parser.parse(new ByteArrayInputStream(gbk), "gbk.txt");
        assertThat(gbkDoc.blocks()).hasSize(1);
        assertThat(gbkDoc.blocks().get(0).text()).isEqualTo("中文编码测试");
    }

    @Test
    void shouldReturnEmptyBlocksForBlankText() {
        ParsedDocument doc = parser.parse(
                new ByteArrayInputStream("  \n\n \t \n".getBytes(StandardCharsets.UTF_8)), "blank.txt");
        assertThat(doc.blocks()).isEmpty();
        assertThat(doc.charCount()).isZero();
    }
}
