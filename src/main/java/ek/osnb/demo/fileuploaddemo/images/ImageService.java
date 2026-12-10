package ek.osnb.demo.fileuploaddemo.images;

import ek.osnb.demo.fileuploaddemo.images.exceptions.ImageNotFoundException;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

/**
 * Ties the three parts together:
 * <ul>
 *     <li>{@link ImageValidator}: validates the format and content</li>
 *     <li>{@link FileStorage}: where the image bytes are stored.</li>
 *     <li>{@link ImageMetadataRepository}: Metadata about the image.</li>
 * </ul>
 */
@Service
class ImageService {
    private final ImageValidator imageValidator;
    private final FileStorage fileStorage;
    private final ImageMetadataRepository imageMetadataRepository;

    ImageService(ImageValidator imageValidator,
                 FileStorage fileStorage,
                 ImageMetadataRepository imageMetadataRepository) {
        this.imageValidator = imageValidator;
        this.fileStorage = fileStorage;
        this.imageMetadataRepository = imageMetadataRepository;
    }

    ImageMetadata upload(MultipartFile file) {
        // 1. Check the file's actual content. Throws InvalidImageException if it's not OK.
        ImageType type = imageValidator.validate(file);

        // 2. Save the bytes under a unique filename (i.e. we don't use the original filename).
        String storedFilename = UUID.randomUUID() + type.extension();
        fileStorage.save(storedFilename, file);

        // 3. Save the metadata, so we can find the file again later.
        try {
            return imageMetadataRepository.save(ImageMetadata.of(
                    storedFilename,
                    file.getOriginalFilename(),
                    type.contentType(),
                    file.getSize()
            ));
        } catch (RuntimeException e) {
            // The file system is not part of the database transaction. If the database
            // save fails, delete the file ourselves so we don't leave orphan files behind.
            fileStorage.delete(storedFilename);
            throw e;
        }
    }

    List<ImageMetadata> findAll() {
        return imageMetadataRepository.findAllByOrderByCreatedAtDesc();
    }

    ImageMetadata findById(UUID id) {
        return imageMetadataRepository.findById(id)
                .orElseThrow(() -> new ImageNotFoundException(id));
    }

    Resource loadContent(ImageMetadata image) {
        Resource content = fileStorage.load(image.getStoredFilename());
        if (!content.exists()) {
            // The database knows about the image, but the file is gone.
            throw new ImageNotFoundException(image.getId());
        }
        return content;
    }
}
