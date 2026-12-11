package ek.osnb.demo.fileuploaddemo.images;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks that the "azure" profile chooses the storage. Doesn't contact Azure: creating the
 * Azure client doesn't log in yet, that only happens when a file is saved or loaded.
 */
class FileStorageProfileTest {

    @Nested
    @SpringBootTest
    class WithoutProfile {
        @Autowired
        FileStorage storage;

        @Test
        void storesFilesOnDisk() {
            assertThat(storage).isInstanceOf(LocalFileStorage.class);
        }
    }

    @Nested
    @SpringBootTest(properties = "AZURE_STORAGE_ENDPOINT=https://example.blob.core.windows.net")
    @ActiveProfiles("azure")
    class WithAzureProfile {
        @Autowired
        FileStorage storage;

        @Test
        void storesFilesInAzureBlobStorage() {
            assertThat(storage).isInstanceOf(AzureBlobFileStorage.class);
        }
    }
}
