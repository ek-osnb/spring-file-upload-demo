package ek.osnb.demo.fileuploaddemo.images.exceptions;

import java.util.UUID;

/** Becomes 404 Not Found. */
public class ImageNotFoundException extends RuntimeException {
    public ImageNotFoundException(UUID id) {
        super("Image " + id + " was not found.");
    }
}
