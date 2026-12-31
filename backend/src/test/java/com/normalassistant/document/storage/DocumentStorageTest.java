package com.normalassistant.document.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DocumentStorageTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldSaveReadAndDeleteDocumentSafely() throws Exception {
        DocumentStorage storage = new DocumentStorage(tempDir.toString());
        byte[] content = "知识库文档内容".getBytes(StandardCharsets.UTF_8);

        String relative = storage.save(7L, 2, "..\\..\\指南.md", content);

        assertThat(relative).startsWith("documents/7/v2/");
        assertThat(relative).doesNotContain("..");
        assertThat(relative).endsWith("指南.md");
        assertThat(storage.exists(relative)).isTrue();
        assertThat(storage.readAllBytes(relative)).isEqualTo(content);

        storage.deleteDocumentDirectory(7L);
        assertThat(storage.exists(relative)).isFalse();
        assertThat(Files.exists(tempDir.resolve("documents").resolve("7"))).isFalse();
    }

    @Test
    void shouldRejectPathTraversalAndSanitizeFilename() throws Exception {
        DocumentStorage storage = new DocumentStorage(tempDir.toString());
        assertThat(DocumentStorage.sanitizeFilename("C:\\Users\\a\\..\\manual.docx"))
                .isEqualTo("manual.docx");
        assertThatThrownBy(() -> storage.open("../outside.txt"))
                .isInstanceOf(IOException.class);
    }

    @Test
    void shouldKeepLongFilenameExtension() {
        String name = "a".repeat(200) + ".docx";
        String sanitized = DocumentStorage.sanitizeFilename(name);
        assertThat(sanitized.length()).isLessThanOrEqualTo(120);
        assertThat(sanitized).endsWith(".docx");
    }
}
