package com.normalassistant.document.parser;

import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

/** 按文件类型路由到对应解析器。 */
@Component
public class DocumentParserRegistry {

    private final Map<String, DocumentParser> parsers;

    public DocumentParserRegistry(List<DocumentParser> parserList) {
        Map<String, DocumentParser> map = new HashMap<>();
        for (DocumentParser parser : parserList) {
            map.put(parser.fileType().toLowerCase(Locale.ROOT), parser);
        }
        this.parsers = Map.copyOf(map);
    }

    public Set<String> supportedTypes() {
        return parsers.keySet();
    }

    public boolean supports(String fileType) {
        return fileType != null && parsers.containsKey(fileType.toLowerCase(Locale.ROOT));
    }

    public ParsedDocument parse(String fileType, InputStream inputStream, String filename) {
        if (fileType == null) {
            throw new DocumentParseException("缺少文件类型");
        }
        DocumentParser parser = parsers.get(fileType.toLowerCase(Locale.ROOT));
        if (parser == null) {
            throw new DocumentParseException("暂不支持的文档类型: " + fileType);
        }
        return parser.parse(inputStream, filename);
    }
}
