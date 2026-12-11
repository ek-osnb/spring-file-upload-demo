package ek.osnb.demo.fileuploaddemo.images;

import com.azure.storage.blob.BlobClient;
import com.azure.storage.blob.BlobContainerClient;
import com.azure.storage.blob.options.BlobParallelUploadOptions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Doesn't contact Azure: the blob client is a Mockito mock, which records the requests the storage
 * sends to it, so the test can check them.
 */
class AzureBlobFileStorageTest {

    @Test
    void uploadsTheContentAndItsContentTypeInOneRequest() {
        BlobContainerClient container = mock(BlobContainerClient.class);
        BlobClient blob = mock(BlobClient.class);
        when(container.getBlobClient("3f2a9c1e.png")).thenReturn(blob);
        MockMultipartFile file = new MockMultipartFile("file", "cat.png", "image/png", new byte[]{1, 2, 3});

        new AzureBlobFileStorage(container).save("3f2a9c1e.png", file);

        // A single request: if it fails, no blob is left behind (ImageService only cleans up after the database)
        ArgumentCaptor<BlobParallelUploadOptions> upload = ArgumentCaptor.forClass(BlobParallelUploadOptions.class);
        verify(blob).uploadWithResponse(upload.capture(), any());
        verifyNoMoreInteractions(blob);
        assertThat(upload.getValue().getHeaders().getContentType()).isEqualTo("image/png");
    }

    @Test
    void neverOverwritesABlobThatAlreadyExists() {
        BlobContainerClient container = mock(BlobContainerClient.class);
        BlobClient blob = mock(BlobClient.class);
        when(container.getBlobClient("3f2a9c1e.png")).thenReturn(blob);
        MockMultipartFile file = new MockMultipartFile("file", "cat.png", "image/png", new byte[]{1, 2, 3});

        new AzureBlobFileStorage(container).save("3f2a9c1e.png", file);

        // "If-None-Match: *" makes Azure refuse the upload if a blob with this name exists
        ArgumentCaptor<BlobParallelUploadOptions> upload = ArgumentCaptor.forClass(BlobParallelUploadOptions.class);
        verify(blob).uploadWithResponse(upload.capture(), any());
        assertThat(upload.getValue().getRequestConditions().getIfNoneMatch()).isEqualTo("*");
    }
}
