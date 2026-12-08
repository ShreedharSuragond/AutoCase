package com.example.autocase.upload;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.UUID;

@Service
public class UploadStorageService {

    private final Path root;

    public UploadStorageService(@Value("${autocase.uploads.dir:./data/uploads}") String uploadsDir) throws IOException {
        this.root = Path.of(uploadsDir).toAbsolutePath().normalize();
        Files.createDirectories(this.root);
    }

    public StoredFile store(MultipartFile file, String category, String ownerEmail) throws IOException {
        String safeCategory = (category == null || category.isBlank() ? "other" : category)
                .trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_-]", "");
        String original = file.getOriginalFilename() != null ? file.getOriginalFilename() : "upload.bin";
        String ext = "";
        int dot = original.lastIndexOf('.');
        if (dot >= 0 && dot < original.length() - 1) {
            ext = original.substring(dot).replaceAll("[^a-zA-Z0-9.]", "");
        }

        UUID id = UUID.randomUUID();
        Path dir = root.resolve(safeCategory);
        Files.createDirectories(dir);
        Path dest = dir.resolve(id + ext);
        Files.copy(file.getInputStream(), dest, StandardCopyOption.REPLACE_EXISTING);

        return new StoredFile(
                id,
                original,
                file.getContentType(),
                file.getSize(),
                safeCategory,
                dest.toString(),
                ownerEmail
        );
    }

    public record StoredFile(
            UUID id,
            String fileName,
            String contentType,
            long sizeBytes,
            String category,
            String absolutePath,
            String ownerEmail
    ) {}
}
