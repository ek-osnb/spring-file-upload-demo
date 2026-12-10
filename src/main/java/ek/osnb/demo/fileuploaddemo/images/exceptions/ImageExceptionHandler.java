package ek.osnb.demo.fileuploaddemo.images.exceptions;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * Turns exceptions into proper HTTP responses instead of "500 Internal Server Error".
 * <p>
 * The body is a standard error format (RFC 9457) that looks like
 * {@code {"status": 400, "title": "Bad Request", "detail": "Only PNG and JPEG images are allowed."}}.
 * The frontend shows the "detail" to the user.
 */
@RestControllerAdvice
class ImageExceptionHandler {

    @ExceptionHandler(InvalidImageException.class)
    ProblemDetail handleInvalidImage(InvalidImageException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(ImageNotFoundException.class)
    ProblemDetail handleImageNotFound(ImageNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    /** Thrown by Spring, before our controller runs, when a file exceeds spring.servlet.multipart.max-file-size. */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ProblemDetail handleTooLarge() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONTENT_TOO_LARGE, "The file is too large.");
    }
}
