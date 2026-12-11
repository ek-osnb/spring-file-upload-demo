# Storing uploaded images with Spring Boot

A small example of the most common way to handle image uploads:

> **The image file goes in file storage. Information *about* the image goes in the database.**

On this branch the files can also be stored in **Azure Blob Storage**; the `main` branch only stores them in a folder on disk.
A Spring profile chooses: by default the app uses `LocalFileStorage` (disk), and with the **`azure` profile** it uses `AzureBlobFileStorage`.

```
Browser ── POST /api/images (multipart/form-data) ──▶ ImageController
                                                           │
                                                           ▼
                                                      ImageService
                   ┌───────────────────────────────────────┼──────────────────────────────────┐
                   ▼                                       ▼                                  ▼
            ImageValidator                           FileStorage                   ImageMetadataRepository
     "is it really a PNG or JPEG?"         disk or Azure: 3f2a9c1e-….png           id, stored filename, original
                                                                                    filename, content type, size
```

## Run it

You need Java 25 and Docker.

```bash
docker compose up -d        # starts MySQL
./mvnw spring-boot:run      # starts the app, which saves the images in the uploads/ folder
```

Open <http://localhost:8080>, upload an image, and look in the `uploads/` folder and in the `image_metadata` table.

`./mvnw test` only needs MySQL running, not Azure.

### With Azure Blob Storage

You also need the [Azure CLI](https://learn.microsoft.com/cli/azure/install-azure-cli).

**Once:** create the storage account and give yourself access, then copy `.env.example` to `.env` and put its address in `AZURE_STORAGE_ENDPOINT`. See [docs/azure-setup.md](docs/azure-setup.md), steps 1–3. Or let a script do steps 1–2: create `.env` first, with the address you want, then run `./scripts/setup-azure-storage.sh`.

**Every time:** start the app with the `azure` profile. It reaches Azure with your `az login`:

```bash
docker compose up -d
./mvnw spring-boot:run -Dspring-boot.run.profiles=azure
```

The uploaded images now go to the `images` container; you can see them in the Azure portal.

## Run it on an Azure VM

The app can run in Docker on a Linux VM, with `compose.vm.yml`: the app with the `azure` profile, and MySQL. Your own settings (the storage account's address, the image, MySQL's passwords) go in `.env`, see `.env.example`. The VM gets a **managed identity**: an Entra ID identity of its own that is allowed to use the storage account. `DefaultAzureCredential` in the container finds it by itself, so no keys or secrets go on the VM, and the code doesn't change.

GitHub Actions runs the tests and builds the Docker image on every push (`.github/workflows/docker-image.yml`) and stores it in GitHub Container Registry (`ghcr.io`), where the VM pulls it from.

How to set it up, for a new VM or one you already have: [docs/azure-setup.md](docs/azure-setup.md), step 4, or in one go with `./scripts/setup-azure-vm.sh`.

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
7. **Hide the storage behind an interface.** On many hosting platforms the local disk is wiped when the app restarts or is redeployed, so in production you'd typically use cloud storage (Amazon S3, Azure Blob Storage, ...). Then you write a new `FileStorage` implementation and nothing else changes. On this branch there are two: `LocalFileStorage` and `AzureBlobFileStorage`. A Spring profile chooses which one Spring creates: `@Profile("azure")` on one and `@Profile("!azure")` on the other, so there is always exactly one.
8. **Keep keys out of your code.** The storage account doesn't even accept keys (`--allow-shared-key-access false`, see [docs/azure-setup.md](docs/azure-setup.md)). The app logs in with `DefaultAzureCredential` (see `AzureStorageConfig`): on your machine it uses your `az login`, and when the app runs in Azure it uses the app's managed identity, which needs the *Storage Blob Data Contributor* role. The storage account's address isn't in the code either: it comes from `.env` (see `.env.example`), which stays out of git.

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
