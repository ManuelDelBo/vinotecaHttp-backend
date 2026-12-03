package com.utn.corralon.features.imageStorage;

import com.cloudinary.Cloudinary;
import com.cloudinary.Uploader;
import com.utn.corralon.exception.ImageStorageUnavailableException;
import com.utn.corralon.features.imageStorage.config.CloudinaryProperties;
import com.utn.corralon.features.imageStorage.model.ImageRef;
import com.utn.corralon.features.imageStorage.model.StoredImage;
import com.utn.corralon.features.imageStorage.model.ValidatedImage;
import com.utn.corralon.features.imageStorage.storage.CloudinaryImageStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** El SDK de Cloudinary esta simulado con Mockito: estas pruebas NUNCA salen a la red ni usan credenciales reales. */
class CloudinaryImageStorageTest {

    private static final ValidatedImage IMAGE = new ValidatedImage(new byte[]{1, 2, 3}, "png");

    private Cloudinary cloudinary;
    private Uploader uploader;
    private CloudinaryImageStorage storage;

    @BeforeEach
    void setUp() {
        cloudinary = mock(Cloudinary.class);
        uploader = mock(Uploader.class);
        when(cloudinary.uploader()).thenReturn(uploader);

        storage = new CloudinaryImageStorage(cloudinary,
                new CloudinaryProperties("demo", "key-123", "secret-456", "vinoteca-dev", 30));
    }

    @Test
    @SuppressWarnings("unchecked")
    void aSuccessfulUploadReturnsPublicIdAndSecureUrl() throws IOException {
        when(uploader.upload(any(), anyMap())).thenAnswer(invocation -> {
            Map<String, Object> options = invocation.getArgument(1);
            String id = (String) options.get("public_id");
            return Map.of("public_id", id, "secure_url", "https://res.cloudinary.com/demo/image/upload/" + id + ".png");
        });

        StoredImage stored = storage.store(IMAGE, "products");

        assertThat(stored.publicId()).startsWith("vinoteca-dev/products/");
        assertThat(stored.imagePath()).isEqualTo(stored.publicId());
        assertThat(stored.secureUrl()).startsWith("https://res.cloudinary.com/demo/image/upload/vinoteca-dev/products/");
    }

    @Test
    @SuppressWarnings("unchecked")
    void theUploadDoesNotOverwriteAndUsesAGeneratedId() throws IOException {
        when(uploader.upload(any(), anyMap())).thenAnswer(invocation -> {
            Map<String, Object> options = invocation.getArgument(1);
            assertThat(options).containsEntry("overwrite", false).containsEntry("resource_type", "image");
            String id = (String) options.get("public_id");
            return Map.of("public_id", id, "secure_url", "https://x/" + id);
        });

        StoredImage first = storage.store(IMAGE, "campaigns");
        StoredImage second = storage.store(IMAGE, "campaigns");

        assertThat(first.publicId()).startsWith("vinoteca-dev/campaigns/").isNotEqualTo(second.publicId());
    }

    @Test
    void aNetworkFailureReportsTheIdThatMayHaveBeenCreated() throws IOException {
        when(uploader.upload(any(), anyMap())).thenThrow(new IOException("timeout con key-123 y secret-456"));

        assertThatThrownBy(() -> storage.store(IMAGE, "products"))
                .isInstanceOfSatisfying(ImageStorageUnavailableException.class, ex -> {
                    assertThat(ex.getOrphanPublicId()).startsWith("vinoteca-dev/products/");
                    // Ni el mensaje para el cliente ni la clave/secreto se filtran.
                    assertThat(ex.getMessage()).doesNotContain("key-123").doesNotContain("secret-456");
                });
    }

    @Test
    void anInvalidResponseIsAFailureAndTheResourceIsReportedForCleanup() throws IOException {
        when(uploader.upload(any(), anyMap())).thenReturn(Map.of("public_id", "otro-id", "secure_url", "https://x/y"));

        assertThatThrownBy(() -> storage.store(IMAGE, "products"))
                .isInstanceOfSatisfying(ImageStorageUnavailableException.class,
                        ex -> assertThat(ex.getOrphanPublicId()).startsWith("vinoteca-dev/products/"));
    }

    @Test
    void aNonHttpsUrlIsRejected() throws IOException {
        when(uploader.upload(any(), anyMap())).thenAnswer(invocation -> {
            Map<String, Object> options = invocation.getArgument(1);
            String id = (String) options.get("public_id");
            return Map.of("public_id", id, "secure_url", "http://insegura/" + id);
        });

        assertThatThrownBy(() -> storage.store(IMAGE, "products")).isInstanceOf(ImageStorageUnavailableException.class);
    }

    // ------------------------------------------------------------------ eliminar

    @Test
    void deleteTreatsOkAndNotFoundAsSuccess() throws IOException {
        when(uploader.destroy(eq("vinoteca-dev/products/a"), anyMap())).thenReturn(Map.of("result", "ok"));
        when(uploader.destroy(eq("vinoteca-dev/products/b"), anyMap())).thenReturn(Map.of("result", "not found"));

        storage.delete(new ImageRef("vinoteca-dev/products/a"));
        storage.delete(new ImageRef("vinoteca-dev/products/b"));

        verify(uploader).destroy(eq("vinoteca-dev/products/a"), anyMap());
        verify(uploader).destroy(eq("vinoteca-dev/products/b"), anyMap());
    }

    @Test
    void deleteFailsOnAnyOtherResult() throws IOException {
        when(uploader.destroy(any(), anyMap())).thenReturn(Map.of("result", "error"));

        assertThatThrownBy(() -> storage.delete(new ImageRef("vinoteca-dev/products/a")))
                .isInstanceOf(ImageStorageUnavailableException.class);
    }

    @Test
    void deleteFailsOnNetworkErrors() throws IOException {
        when(uploader.destroy(any(), anyMap())).thenThrow(new IOException("sin red"));

        assertThatThrownBy(() -> storage.delete(new ImageRef("vinoteca-dev/products/a")))
                .isInstanceOf(ImageStorageUnavailableException.class);
    }

    @Test
    void aLocalReferenceNeverReachesCloudinary() throws IOException {
        storage.delete(new ImageRef(null));

        verify(uploader, never()).destroy(any(), anyMap());
    }

    // ------------------------------------------------------------------ propiedades

    @Test
    void propertiesNeverPrintTheSecrets() {
        CloudinaryProperties properties = new CloudinaryProperties("demo", "key-123", "secret-456", " /vinoteca-dev/ ", null);

        assertThat(properties.toString()).doesNotContain("key-123").doesNotContain("secret-456");
        assertThat(properties.folder()).isEqualTo("vinoteca-dev");
        assertThat(properties.timeoutSeconds()).isEqualTo(30);
        assertThat(properties.isConfigured()).isTrue();
    }

    @Test
    void propertiesWithAMissingValueAreNotConfigured() {
        assertThat(new CloudinaryProperties("demo", "key", "", "f", 5).isConfigured()).isFalse();
        assertThat(new CloudinaryProperties(null, null, null, null, null).isConfigured()).isFalse();
        assertThat(new CloudinaryProperties(null, null, null, null, null).folder()).isEqualTo("vinoteca");
    }
}
