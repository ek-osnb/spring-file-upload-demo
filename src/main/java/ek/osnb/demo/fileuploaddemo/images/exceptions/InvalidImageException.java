package ek.osnb.demo.fileuploaddemo.images.exceptions;

/** The uploaded file is not an image we accept. Becomes 400 Bad Request. */
public class InvalidImageException extends RuntimeException {
    public InvalidImageException(String message) {
        super(message);
    }
}
