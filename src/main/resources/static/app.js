// Same limit as spring.servlet.multipart.max-file-size in application.properties
const MAX_FILE_SIZE = 2 * 1024 * 1024;

const form = document.querySelector("#upload-form");
const fileInput = document.querySelector("#file");
const statusText = document.querySelector("#status");
const gallery = document.querySelector("#gallery");

form.addEventListener("submit", handleSubmit);
loadImages();

async function handleSubmit(event) {
    event.preventDefault();
    const file = fileInput.files[0];

    if (file.size > MAX_FILE_SIZE) {
        statusText.textContent = "The file is too large (max 2 MB).";
        return;
    }

    statusText.textContent = "Uploading...";
    try {
        const image = await uploadImage(file);
        gallery.prepend(createImageElement(image));
        statusText.textContent = "Image uploaded!";
        form.reset();
    } catch (error) {
        statusText.textContent = error.message;
    }
}

async function uploadImage(file) {
    // FormData sends the file as multipart/form-data, the standard way to upload files.
    // The name "file" must match @RequestParam("file") in ImageController.
    const formData = new FormData();
    formData.append("file", file);

    const response = await fetch("/api/images", { method: "POST", body: formData });

    if (!response.ok) {
        // Errors look like { "status": 400, "detail": "Only PNG and JPEG images are allowed." }
        const error = await response.json().catch(() => null);
        throw new Error(error?.detail ?? `Upload failed (HTTP ${response.status}).`);
    }

    return response.json(); // { id, url, originalFilename }
}

async function loadImages() {
    const response = await fetch("/api/images");
    const images = await response.json();
    gallery.append(...images.map(createImageElement));
}

function createImageElement(image) {
    const img = document.createElement("img");
    img.src = image.url; // e.g. /api/images/3f2a..., served by ImageController
    img.alt = image.originalFilename;

    const caption = document.createElement("figcaption");
    // textContent (not innerHTML), so a filename like "<script>.png" is shown as text, not run.
    caption.textContent = image.originalFilename;

    const figure = document.createElement("figure");
    figure.append(img, caption);
    return figure;
}
