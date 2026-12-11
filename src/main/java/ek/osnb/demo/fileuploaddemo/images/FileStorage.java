package ek.osnb.demo.fileuploaddemo.images;

import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

/**
 * Abstraction for file storage.
 * <p>
 * {@link LocalFileStorage} uses local disk storage. That's the default.
 * {@link AzureBlobFileStorage} uses Azure Blob Storage, when the "azure" profile is active.
 * Can also be implemented with Amazon S3 bucket, etc.
 */
interface FileStorage {

    void save(String filename, MultipartFile file);

    /** The returned resource may not exist: check {@link Resource#exists()}. */
    Resource load(String filename);

    void delete(String filename);
}
