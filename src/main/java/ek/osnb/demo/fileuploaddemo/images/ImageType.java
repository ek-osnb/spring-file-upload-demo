package ek.osnb.demo.fileuploaddemo.images;

import ek.osnb.demo.fileuploaddemo.images.exceptions.InvalidImageException;

import java.util.Locale;

/**
 * The image formats we accept, with the file extension and Content-Type we use for each.
 * To accept another format, add it here and in {@link #fromFormat(String)}.
 */
enum ImageType {
    PNG(".png", "image/png"),
    JPEG(".jpg", "image/jpeg");

    private final String extension;
    private final String contentType;

    ImageType(String extension, String contentType) {
        this.extension = extension;
        this.contentType = contentType;
    }

    String extension() {
        return extension;
    }

    String contentType() {
        return contentType;
    }

    /**
     * @param format the format name Java's ImageIO detected, e.g. "png" or "JPEG"
     * @throws InvalidImageException if it's a format we don't accept (becomes 400 Bad Request)
     */
    static ImageType fromFormat(String format) {
        return switch (format.toLowerCase(Locale.ROOT)) {
            case "png" -> PNG;
            case "jpeg" -> JPEG;
            default -> throw new InvalidImageException("Only PNG and JPEG images are allowed.");
        };
    }
}
