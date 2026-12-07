package com.acme.files;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class AttachmentService {
    private final Path baseDir;

    public AttachmentService(Path baseDir) {
        this.baseDir = baseDir.toAbsolutePath().normalize();
    }

    public byte[] read(String tenant, String fileName) throws IOException {
        if (fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) {
            throw new IllegalArgumentException("Invalid file name");
        }
        return Files.readAllBytes(baseDir.resolve(tenant).resolve(fileName));
    }
}
