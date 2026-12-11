package ek.osnb.demo.fileuploaddemo.images;

import com.azure.core.util.BinaryData;
import com.azure.core.util.Context;
import com.azure.storage.blob.BlobClient;
import com.azure.storage.blob.BlobContainerClient;
import com.azure.storage.blob.models.BlobHttpHeaders;
import com.azure.storage.blob.models.BlobRequestConditions;
import com.azure.storage.blob.options.BlobParallelUploadOptions;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/**
 * Stores files as blobs in an Azure Blob Storage container (see {@link AzureStorageConfig}).
 * The blob name is the filename ImageService generated, e.g. "3f2a9c1e-....png".
 * <p>
 * There are two FileStorage implementations: this one and {@link LocalFileStorage}. A Spring profile
 * chooses between them: with the "azure" profile active, Spring creates this one; without it, LocalFileStorage.
 * The profile also makes Spring read application-azure.properties, which takes the storage account's address
 * from the AZURE_STORAGE_ENDPOINT environment variable or the .env file (see .env.example).
 * <p>
 * Turn the profile on with the environment variable {@code SPRING_PROFILES_ACTIVE=azure} (see compose.vm.yml),
 * or on your machine with {@code ./mvnw spring-boot:run -Dspring-boot.run.profiles=azure}.
 */
@Profile("azure")
@Component
class AzureBlobFileStorage implements FileStorage {
    private final BlobContainerClient container;

    AzureBlobFileStorage(BlobContainerClient container) {
        this.container = container;
    }

    @Override
    public void save(String filename, MultipartFile file) {
        // So the image is also shown correctly when opened in the Azure portal. The type comes
        // from the extension WE chose (after validating the content), not from the client.
        String contentType = MediaTypeFactory.getMediaType(filename)
                .orElse(MediaType.APPLICATION_OCTET_STREAM)
                .toString();

        try (InputStream content = file.getInputStream()) {
            // The content and its content type go to Azure in ONE request, so a failure can't leave a
            // blob behind: ImageService only deletes the file again when saving the metadata fails.
            BlobParallelUploadOptions upload = new BlobParallelUploadOptions(BinaryData.fromStream(content, file.getSize()))
                    .setHeaders(new BlobHttpHeaders().setContentType(contentType))
                    // "If-None-Match: *": Azure refuses the upload if a blob with this name already exists
                    .setRequestConditions(new BlobRequestConditions().setIfNoneMatch("*"));

            container.getBlobClient(filename).uploadWithResponse(upload, Context.NONE);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read uploaded file " + filename, e);
        }
    }

    @Override
    public Resource load(String filename) {
        return new BlobResource(container.getBlobClient(filename));
    }

    @Override
    public void delete(String filename) {
        container.getBlobClient(filename).deleteIfExists();
    }

    /**
     * Makes a blob look like any other Spring {@link Resource} (a file, a classpath file, ...),
     * so ImageController can return it without knowing where it comes from.
     */
    private static class BlobResource extends AbstractResource {
        private final BlobClient blob;

        BlobResource(BlobClient blob) {
            this.blob = blob;
        }

        @Override
        public boolean exists() {
            return blob.exists();
        }

        @Override
        public long contentLength() {
            return blob.getProperties().getBlobSize();
        }

        @Override
        public InputStream getInputStream() {
            return blob.openInputStream();
        }

        @Override
        public String getDescription() {
            return "Azure blob [" + blob.getBlobUrl() + "]";
        }
    }
}
