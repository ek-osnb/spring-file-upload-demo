package ek.osnb.demo.fileuploaddemo.images;

import ek.osnb.demo.fileuploaddemo.images.exceptions.InvalidImageException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageValidatorTest {
    private final ImageValidator validator = new ImageValidator();

    @Test
    void acceptsPng() throws IOException {
        assertThat(validator.validate(uploadedImage("png", 10, 10))).isEqualTo(ImageType.PNG);
    }

    @Test
    void acceptsJpeg() throws IOException {
        assertThat(validator.validate(uploadedImage("jpeg", 10, 10))).isEqualTo(ImageType.JPEG);
    }

    @Test
    void rejectsTextFilePretendingToBePng() {
        var file = new MockMultipartFile("file", "cat.png", "image/png", "not an image".getBytes());

        assertThatThrownBy(() -> validator.validate(file))
                .isInstanceOf(InvalidImageException.class)
                .hasMessage("The file is not an image.");
    }

    @Test
    void rejectsOtherImageFormatsEvenWithPngName() throws IOException {
        var gif = uploadedImage("gif", 10, 10);

        assertThatThrownBy(() -> validator.validate(gif))
                .isInstanceOf(InvalidImageException.class)
                .hasMessage("Only PNG and JPEG images are allowed.");
    }

    @Test
    void rejectsEmptyFile() {
        var file = new MockMultipartFile("file", "empty.png", "image/png", new byte[0]);

        assertThatThrownBy(() -> validator.validate(file))
                .isInstanceOf(InvalidImageException.class)
                .hasMessage("The file is empty.");
    }

    @Test
    void rejectsImagesWithTooManyPixels() throws IOException {
        var wide = uploadedImage("png", ImageValidator.MAX_WIDTH + 1, 1);

        assertThatThrownBy(() -> validator.validate(wide))
                .isInstanceOf(InvalidImageException.class)
                .hasMessageStartingWith("The image is too large");
    }

    /** Creates a real image in memory and wraps it as if it was uploaded as "image.png". */
    private static MockMultipartFile uploadedImage(String format, int width, int height) throws IOException {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(image, format, bytes);
        return new MockMultipartFile("file", "image.png", "image/png", bytes.toByteArray());
    }
}
