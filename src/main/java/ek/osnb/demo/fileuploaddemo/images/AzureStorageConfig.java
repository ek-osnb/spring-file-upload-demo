package ek.osnb.demo.fileuploaddemo.images;

import com.azure.identity.DefaultAzureCredentialBuilder;
import com.azure.storage.blob.BlobContainerClient;
import com.azure.storage.blob.BlobServiceClientBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Connects to the blob container where the images are stored. Only with the "azure" profile, like
 * {@link AzureBlobFileStorage}: the settings come from application-azure.properties.
 * How to create the storage account and container: docs/azure-setup.md.
 */
@Profile("azure")
@Configuration
class AzureStorageConfig {

    @Bean
    BlobContainerClient imageContainer(@Value("${app.azure.storage.endpoint}") String endpoint,
                                       @Value("${app.azure.storage.container-name}") String containerName) {
        return new BlobServiceClientBuilder()
                .endpoint(endpoint)
                // No keys or passwords in the code. DefaultAzureCredential finds a login by itself:
                // on your machine it uses "az login", in Azure it uses the app's managed identity.
                .credential(new DefaultAzureCredentialBuilder().build())
                .buildClient()
                .getBlobContainerClient(containerName);
    }
}
