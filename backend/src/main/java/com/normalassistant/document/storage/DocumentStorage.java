package com.normalassistant.document.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.UUID;
import java.util.stream.Stream;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 原始文档落盘（source/ 目录），数据库只存相对路径。 */
@Component
public class DocumentStorage {

    private final Path root;

    public DocumentStorage(@Value("${normalassistant.storage.source-dir:../source}") String sourceDir) {
        this.root = Paths.get(sourceDir).toAbsolutePath().normalize();
    }

    public Path root() {
        return root;
    }

    /**
     * 保存上传文件到 {@code source/documents/{documentId}/v{versionNo}/} 下，返回相对 source 的路径（使用 / 分隔）。
     */
    public String save(long documentId, int versionNo, String originalFilename, byte[] bytes) throws IOException {
        String safeName = sanitizeFilename(originalFilename);
        Path dir = root.resolve("documents")
                .resolve(String.valueOf(documentId))
                .resolve("v" + versionNo)
                .normalize();
        ensureInsideRoot(dir);
        Files.createDirectories(dir);
        Path target = dir.resolve(UUID.randomUUID() + "_" + safeName).normalize();
        ensureInsideRoot(target);
        Files.write(target, bytes);
        return root.relativize(target).toString().replace('\\', '/');
    }

    public InputStream open(String relativePath) throws IOException {
        Path path = resolveInsideRoot(relativePath);
        if (!Files.isRegularFile(path)) {
            throw new IOException("文档文件不存在: " + relativePath);
        }
        return Files.newInputStream(path);
    }

    public byte[] readAllBytes(String relativePath) throws IOException {
        return Files.readAllBytes(resolveInsideRoot(relativePath));
    }

    public boolean exists(String relativePath) {
        try {
            return Files.isRegularFile(resolveInsideRoot(relativePath));
        } catch (IOException ex) {
            return false;
        }
    }

    public void delete(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            return;
        }
        try {
            Files.deleteIfExists(resolveInsideRoot(relativePath));
        } catch (IOException ignored) {
            // 删除源文件失败不阻断数据库清理，记录留给运维排查
        }
    }

    /** 删除某个逻辑文档的整个 source 子目录。 */
    public void deleteDocumentDirectory(long documentId) {
        Path dir = root.resolve("documents").resolve(String.valueOf(documentId)).normalize();
        try {
            ensureInsideRoot(dir);
            if (!Files.exists(dir)) {
                return;
            }
            try (Stream<Path> walk = Files.walk(dir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                        // 同上，不阻断主流程
                    }
                });
            }
        } catch (IOException | IllegalArgumentException ignored) {
            // 清理失败不阻断数据库删除
        }
    }

    private Path resolveInsideRoot(String relativePath) throws IOException {
        if (relativePath == null || relativePath.isBlank()) {
            throw new IOException("文件相对路径为空");
        }
        Path path = root.resolve(relativePath.replace('\\', '/')).normalize();
        ensureInsideRoot(path);
        return path;
    }

    private void ensureInsideRoot(Path path) throws IOException {
        if (!path.startsWith(root)) {
            throw new IOException("非法文档路径（越界）");
        }
    }

    public static String sanitizeFilename(String originalFilename) {
        String name = originalFilename == null ? "document" : originalFilename;
        name = name.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.strip();
        if (name.isEmpty()) {
            name = "document";
        }
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        if (name.length() > 120) {
            int dot = name.lastIndexOf('.');
            String ext = dot > 0 && name.length() - dot <= 10 ? name.substring(dot) : "";
            name = name.substring(0, 120 - ext.length()) + ext;
        }
        return name;
    }
}
