package com.filemate.server.infrastructure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * 本地文件系统存储实现。
 */
@Component // 注入
public class LocalAttachmentStorage implements AttachmentStorage {

    private static final Logger log = LoggerFactory.getLogger(LocalAttachmentStorage.class);

    private final Path rootPath;

    public LocalAttachmentStorage(@Value("${filemate.storage-root}") String rootPath) {
        this.rootPath = Path.of(rootPath).toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.rootPath);
            log.info("Attachment storage root: {}", this.rootPath);
        } catch (Exception e) {
            throw new RuntimeException("Failed to create storage root: " + this.rootPath, e);
        }
    }

    @Override
    public String store(InputStream inputStream, String storageKey) throws Exception {
        Path target = resolveSafe(storageKey);
        Files.createDirectories(target.getParent());
        Files.copy(inputStream, target, StandardCopyOption.REPLACE_EXISTING);
        return storageKey;
    }

    @Override
    public InputStream open(String storageKey) throws Exception {
        return Files.newInputStream(resolveSafe(storageKey));
    }

    @Override
    public void delete(String storageKey) throws Exception {
        Path target = resolveSafe(storageKey);
        Files.deleteIfExists(target);
    }

    @Override
    public String getRootPath() {
        return rootPath.toString();
    }

    private Path resolveSafe(String storageKey) {
        Path resolved = rootPath.resolve(storageKey).toAbsolutePath().normalize();
        if (!resolved.startsWith(rootPath)) {
            throw new SecurityException("Attachment path traversal rejected: " + storageKey);
        }
        return resolved;
    }
}
