package ek.osnb.demo.fileuploaddemo.images;

import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/images")
class ImageController {

    // DTO for JSON response.
    record ImageResponse(UUID id, String url, String originalFilename) {
        static ImageResponse from(ImageMetadata image) {
            return new ImageResponse(
                    image.getId(),
                    "/api/images/" + image.getId(),
                    image.getOriginalFilename()
            );
        }
    }

    private final ImageService imageService;

    ImageController(ImageService imageService) {
        this.imageService = imageService;
    }

    /**
     * Upload an image. The request must be multipart/form-data with the file
     * in a field called "file" (see FormData in app.js).
     * <p>
     *     Use it with curl:
     *     <pre>
     *     curl -F "file=@/path/to/file.jpg" http://localhost:8080/api/images
     *     </pre>
     * </p>
     * @return 201 Created, with a Location header pointing at the new image and a JSON body with the same information.
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<ImageResponse> upload(@RequestParam("file") MultipartFile file) {
        ImageResponse response = ImageResponse.from(imageService.upload(file));

        // 201 Created, with a Location header pointing at the new image.
        return ResponseEntity.created(URI.create(response.url())).body(response);
    }

    /**
     * List all images, newest first.
     */
    @GetMapping
    List<ImageResponse> list() {
        return imageService.findAll().stream()
                .map(ImageResponse::from)
                .toList();
    }

    /**
     * Return the image itself, so it can be used directly in {@code <img src="...">}.
     */
    @GetMapping("/{id}")
    ResponseEntity<Resource> download(@PathVariable UUID id) {
        ImageMetadata image = imageService.findById(id);
        Resource content = imageService.loadContent(image);

        return ResponseEntity.ok()
                // The content type we detected when the file was uploaded.
                .contentType(MediaType.parseMediaType(image.getContentType()))
                .body(content);
    }
}
