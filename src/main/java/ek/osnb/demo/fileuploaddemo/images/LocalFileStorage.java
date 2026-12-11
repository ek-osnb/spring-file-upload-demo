package ek.osnb.demo.fileuploaddemo.images;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Stores files in a folder locally. The folder is set by
 * {@code app.upload-dir} in application.properties.
 * <p>
 * Used when the "azure" profile is NOT active ({@code !azure}). See {@link AzureBlobFileStorage}.
 */
@Profile("!azure")
@Component
class LocalFileStorage implements FileStorage {
    private final Path uploadDir;

    LocalFileStorage(@Value("${app.upload-dir}") String uploadDir) throws IOException {
        this.uploadDir = Path.of(uploadDir).toAbsolutePath().normalize();
        // Create the folder if it doesn't exist yet.
        Files.createDirectories(this.uploadDir);
    }

    @Override
    public void save(String filename, MultipartFile file) {
        try (InputStream content = file.getInputStream()) {
            Files.copy(content, resolve(filename));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not save file " + filename, e);
        }
    }

    @Override
    public Resource load(String filename) {
        return new FileSystemResource(resolve(filename));
    }

    @Override
    public void delete(String filename) {
        try {
            Files.deleteIfExists(resolve(filename));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not delete file " + filename, e);
        }
    }

    /**
     * Safety net: only ever touch files directly inside the upload folder, even if a
     * filename like "../../secret.txt" were to sneak in.
     */
    private Path resolve(String filename) {
        Path file = uploadDir.resolve(filename).normalize();
        if (!uploadDir.equals(file.getParent())) {
            throw new IllegalArgumentException("Invalid filename: " + filename);
        }
        return file;
    }
}
