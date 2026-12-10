# Storing uploaded images with Spring Boot

A small example of the most common way to handle image uploads:

> **The image file goes in file storage. Information *about* the image goes in the database.**

```
Browser ── POST /api/images (multipart/form-data) ──▶ ImageController
                                                           │
                                                           ▼
                                                      ImageService
                   ┌───────────────────────────────────────┼──────────────────────────────────┐
                   ▼                                       ▼                                  ▼
            ImageValidator                           FileStorage                   ImageMetadataRepository
     "is it really a PNG or JPEG?"         uploads/3f2a9c1e-….png  (the bytes)     id, stored filename, original
                                                                                    filename, content type, size
```

## Run it

You need Java 25 and Docker.

```bash
docker compose up -d        # starts MySQL
./mvnw spring-boot:run      # starts the app
```

Open <http://localhost:8080>, upload an image, and look in the `uploads/` folder and the `image_metadata` table.

`./mvnw test` also needs MySQL running.

## The API

| Method | URL                | What it does                                                                                   |
|--------|--------------------|------------------------------------------------------------------------------------------------|
| `POST` | `/api/images`      | Upload an image (`multipart/form-data`, field name `file`). Returns `201` and `{ id, url, originalFilename }` |
| `GET`  | `/api/images`      | List all images, newest first                                                                  |
| `GET`  | `/api/images/{id}` | The image itself, so it can be used directly as `<img src="/api/images/{id}">`                 |

Errors are JSON with a `detail` message you can show to the user:

```json
{ "status": 400, "title": "Bad Request", "detail": "Only PNG and JPEG images are allowed." }
```

Try it without the browser:

```bash
curl -F "file=@path/to/photo.jpg" http://localhost:8080/api/images
```

## Rules worth following

1. **Don't put the image in the database.** Databases *can* store bytes (a BLOB), but it makes the database big, backups slow, and every image request a database query. Store the file in file storage and its name in the database.
2. **Never trust what the client tells you.** The filename, the extension and the `Content-Type` header are all set by the client and can be faked. `ImageValidator` reads the actual bytes. Checking in JavaScript only gives the user a faster message; the server must always check again.
3. **Choose the filename yourself.** Two users can both upload `image.png`, and a name like `../../application.properties` could write outside the folder. The file is saved under a random UUID; the original name is only kept for display.
4. **Limit the size**, both in bytes (`spring.servlet.multipart.max-file-size`, which is only 1MB by default) and in pixels (a small PNG can decode into gigabytes of memory).
5. **Serve the file with the content type you detected**, not the one the client sent.
6. **Files are not part of database transactions.** If saving the metadata fails, `ImageService` deletes the file again so no orphan files are left behind.
7. **Hide the storage behind an interface.** On many hosting platforms the local disk is wiped when the app restarts or is redeployed, so in production you'd typically use cloud storage (Amazon S3, Azure Blob Storage, ...). Then you write a new `FileStorage` implementation and nothing else changes.

## Using it in your own project

Store the image's id on the entity the image belongs to:

```java
@Entity
class Product {
    @Id
    @GeneratedValue
    private Long id;
    private String name;
    private UUID imageId; // the id returned by POST /api/images
}
```

On the frontend: upload the image first, take the `id` from the response, and send it along when you create the product. To show it, use `<img src="/api/images/{imageId}">`.

## Ideas for extending it

- Add `DELETE /api/images/{id}`, which removes both the file and the database row.
- Accept another format, such as GIF (see `ImageType`).
- Only let logged-in users upload.
