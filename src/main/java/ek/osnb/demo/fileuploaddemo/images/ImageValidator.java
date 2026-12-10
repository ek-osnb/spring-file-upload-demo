package ek.osnb.demo.fileuploaddemo.images;

import ek.osnb.demo.fileuploaddemo.images.exceptions.InvalidImageException;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;

/**
 * Decides whether an uploaded file is an image we accept.
 * <p>
 * The maximum file size is not checked here: Spring already rejects files larger
 * than {@code spring.servlet.multipart.max-file-size} (see application.properties)
 * before our code runs.
 */
@Component
class ImageValidator {

    // A small file can decode into a huge image (decompression bomb).
    static final int MAX_WIDTH = 4096;
    static final int MAX_HEIGHT = 4096;

    ImageType validate(MultipartFile file) {
        validateNotEmpty(file);

        try (
                InputStream content = file.getInputStream();
                ImageInputStream imageStream = ImageIO.createImageInputStream(content)
        ) {

            ImageReader reader = getImageReader(imageStream);

            try {
                reader.setInput(imageStream);

                ImageType type = ImageType.fromFormat(reader.getFormatName());

                validateDimensions(reader);
                validateContent(reader);

                return type;
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw new InvalidImageException("The file could not be read as an image.");
        }
    }

    private void validateNotEmpty(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new InvalidImageException("The file is empty.");
        }
    }

    /**
     * @param stream the image bytes
     * @return an ImageReader for the file's format. This can be any format Java can read (also GIF, BMP, ...);
     *         {@link ImageType#fromFormat} decides which formats we accept.
     * @throws InvalidImageException if the file is not an image
     */
    private ImageReader getImageReader(ImageInputStream stream) {
        if (stream == null) {
            throw new InvalidImageException("Could not read the image.");
        }

        // Java's ImageIO looks at the first bytes of the file to work out the format.
        Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);

        if (!readers.hasNext()) {
            throw new InvalidImageException("The file is not an image.");
        }

        return readers.next();
    }

    /**
     * @param reader the image reader
     * @throws InvalidImageException if the image is too large
     */
    private void validateDimensions(ImageReader reader) throws IOException {
        int width = reader.getWidth(0);
        int height = reader.getHeight(0);
        if (width > MAX_WIDTH || height > MAX_HEIGHT) {
            throw new InvalidImageException(
                    "The image is too large (max " + MAX_WIDTH + "x" + MAX_HEIGHT + " pixels).");
        }
    }

    /**
     * @param reader the image reader
     * @throws IOException if the image is broken or otherwise can't be decoded
     *         ({@link #validate} turns this into an InvalidImageException)
     */
    private void validateContent(ImageReader reader)
            throws IOException {

        // Decode the whole image, to make sure the file isn't broken.
        reader.read(0);
    }
}
