package com.utn.vinoteca.features.imageStorage;

import com.utn.vinoteca.exception.ImageStorageUnavailableException;
import com.utn.vinoteca.features.imageStorage.model.ImageRef;
import com.utn.vinoteca.features.imageStorage.model.PendingReason;
import com.utn.vinoteca.features.imageStorage.model.StoredImage;
import com.utn.vinoteca.features.imageStorage.model.ValidatedImage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Orden de los pasos, compensacion y outbox, con Cloudinary falso y outbox en memoria. La atomicidad con la base
 * se prueba con MySQL real en ImageOutboxIntegrationTest.
 */
class ImageOperationTest {

    private static final ValidatedImage IMAGE = new ValidatedImage(new byte[]{1, 2, 3}, "png");

    private FakeImageStorage cloud;
    private InMemoryDeletionOutbox outbox;
    private ImageStorageGateway gateway;

    @BeforeEach
    void setUp() {
        cloud = new FakeImageStorage();
        outbox = new InMemoryDeletionOutbox();
        gateway = new ImageStorageGateway(cloud, outbox);
    }

    @AfterEach
    void cleanTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    private StoredImage inCloud(String publicId) {
        StoredImage stored = new StoredImage(publicId, publicId, "https://x/" + publicId);
        cloud.live.put(publicId, stored);
        return stored;
    }

    // ------------------------------------------------------------------ subidas

    @Test
    void everyUploadIsRecordedBeforeTheResourceExists() {
        cloud.afterStore = publicId -> assertThat(outbox.open()).contains(publicId);

        StoredImage stored = gateway.begin().store(IMAGE, "products");

        assertThat(outbox.open()).containsExactly(stored.publicId());
        assertThat(outbox.rows.get(stored.publicId()).reason).isEqualTo(PendingReason.UPLOAD_COMPENSATION_FAILED);
    }

    @Test
    void ifTheUploadCannotBeRecorded_nothingIsUploaded() {
        outbox.failOnReserve = true;

        assertThatThrownBy(() -> gateway.begin().store(IMAGE, "products")).isInstanceOf(IllegalStateException.class);

        assertThat(cloud.storeCalls).isZero();
    }

    @Test
    void confirmingClosesTheUploadRecords() {
        ImageOperation operation = gateway.begin();
        operation.store(IMAGE, "products");
        operation.store(IMAGE, "products");

        operation.confirmUploads();

        assertThat(outbox.open()).isEmpty();
        assertThat(cloud.live).hasSize(2);
    }

    @Test
    void anUploadThatWasAlreadyBeingDiscardedCannotBeConfirmed() {
        ImageOperation operation = gateway.begin();
        StoredImage stored = operation.store(IMAGE, "products");
        outbox.claimFirstAttempt(stored.publicId());

        assertThatThrownBy(operation::confirmUploads).isInstanceOf(ImageStorageUnavailableException.class);
    }

    @Test
    void ifTheThirdUploadFails_theFirstTwoAreUndone_andTheThirdStaysRecorded() {
        cloud.failStoreOnCall = 3;
        ImageOperation operation = gateway.begin();
        operation.store(IMAGE, "products");
        operation.store(IMAGE, "products");

        assertThatThrownBy(() -> operation.store(IMAGE, "products")).isInstanceOf(ImageStorageUnavailableException.class);
        operation.abort();

        assertThat(cloud.live).isEmpty();
        // La respuesta de la tercera se perdio: no se sabe si existe, asi que queda para el reintento.
        assertThat(outbox.open()).hasSize(1);
    }

    @Test
    void anUploadThatFailedAfterReachingCloudinary_remainsRecorded() {
        cloud.failStoreOnCall = 1;
        cloud.failedStoreStillCreatesResource = true;
        ImageOperation operation = gateway.begin();

        assertThatThrownBy(() -> operation.store(IMAGE, "campaigns")).isInstanceOf(ImageStorageUnavailableException.class);
        operation.abort();

        assertThat(outbox.open()).containsExactlyElementsOf(cloud.live.keySet());
        // No se borra enseguida: Cloudinary podria estar terminando de crearlo.
        assertThat(cloud.deleteCalls).isEmpty();
    }

    @Test
    void ifCompensationFails_theResourcesStayRecorded() {
        ImageOperation operation = gateway.begin();
        StoredImage first = operation.store(IMAGE, "products");
        StoredImage second = operation.store(IMAGE, "products");

        cloud.failAllDeletes = true;
        operation.abort();

        assertThat(outbox.open()).containsExactlyInAnyOrder(first.publicId(), second.publicId());
        assertThat(outbox.rows.get(first.publicId()).error).contains("ImageStorageUnavailableException");
    }

    @Test
    void abortIsIdempotent() {
        ImageOperation operation = gateway.begin();
        operation.store(IMAGE, "products");

        operation.abort();
        operation.abort();

        assertThat(cloud.deleteCalls).hasSize(1);
        assertThat(outbox.open()).isEmpty();
    }

    @Test
    void abortingAfterTheCommitDeletesNothing() {
        ImageOperation operation = gateway.begin();
        operation.store(IMAGE, "products");
        operation.confirmUploads();
        operation.afterCommit();

        operation.abort();

        assertThat(cloud.live).hasSize(1);
        assertThat(cloud.deleteCalls).isEmpty();
    }

    @Test
    void ifTheCommitHappenedButAnErrorArrivedAnyway_abortKeepsTheReferencedUpload() {
        ImageOperation operation = gateway.begin();
        operation.store(IMAGE, "products");
        operation.confirmUploads();

        operation.abort();

        assertThat(cloud.live).hasSize(1);
        assertThat(cloud.deleteCalls).isEmpty();
    }

    // ------------------------------------------------------------------ borrados

    @Test
    void aDeletionIsRecordedWithTheChange_andRunsOnlyAfterTheCommit() {
        StoredImage previous = inCloud("vinoteca-dev/campaigns/viejo");
        ImageOperation operation = gateway.begin();

        operation.deleteOnCommit(previous.ref());

        assertThat(outbox.open()).containsExactly(previous.publicId());
        assertThat(cloud.live).isNotEmpty();

        operation.afterCommit();

        assertThat(cloud.live).isEmpty();
        assertThat(outbox.open()).isEmpty();
    }

    @Test
    void ifTheChangeIsRolledBack_nothingIsDeleted() {
        StoredImage previous = inCloud("vinoteca-dev/campaigns/anterior");
        ImageOperation operation = gateway.begin();
        operation.deleteOnCommit(previous.ref());

        operation.abort();

        assertThat(cloud.live).containsKey(previous.publicId());
        assertThat(cloud.deleteCalls).isEmpty();
    }

    @Test
    void insideATransactionNothingIsDeletedYet() {
        StoredImage previous = inCloud("vinoteca-dev/products/viejo");
        ImageOperation operation = gateway.begin();
        operation.deleteOnCommit(previous.ref());
        TransactionSynchronizationManager.setActualTransactionActive(true);

        operation.afterCommit();

        assertThat(cloud.live).isNotEmpty();
        assertThat(outbox.open()).containsExactly(previous.publicId());
    }

    @Test
    void ifTheDeletionFailsAfterTheCommit_itStaysRecordedAndNothingIsThrown() {
        cloud.failAllDeletes = true;
        ImageOperation operation = gateway.begin();
        operation.deleteOnCommit(new ImageRef("vinoteca-dev/products/viejo"));

        operation.afterCommit();

        assertThat(outbox.open()).containsExactly("vinoteca-dev/products/viejo");
        assertThat(outbox.rows.get("vinoteca-dev/products/viejo").attempts).isEqualTo(1);
    }

    @Test
    void ifTheOutboxFailsAfterTheCommit_theOperationDoesNotBreak() {
        ImageOperation operation = gateway.begin();
        operation.deleteOnCommit(inCloud("vinoteca-dev/products/x").ref());
        outbox.failOnClaim = true;

        operation.afterCommit();

        assertThat(outbox.open()).containsExactly("vinoteca-dev/products/x");
        assertThat(cloud.deleteCalls).isEmpty();
    }

    @Test
    void ifTheDeletionCannotBeRecorded_theErrorReachesTheTransaction() {
        outbox.failOnEnqueue = true;
        ImageOperation operation = gateway.begin();

        assertThatThrownBy(() -> operation.deleteOnCommit(inCloud("vinoteca-dev/products/x").ref()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aReferencedResourceIsNeverDeleted() {
        StoredImage image = inCloud("vinoteca-dev/products/en-uso");
        ImageOperation operation = gateway.begin();
        operation.deleteOnCommit(image.ref());
        outbox.referenced.add(image.publicId());

        operation.afterCommit();

        assertThat(cloud.deleteCalls).isEmpty();
        assertThat(outbox.rows.get(image.publicId()).error).startsWith("EN USO");
    }

    @Test
    void withoutAPublicIdThereIsNothingToDelete() {
        ImageOperation operation = gateway.begin();

        operation.deleteOnCommit(ImageRef.ofNullable(null));
        operation.deleteOnCommit(ImageRef.ofNullable("  "));
        operation.afterCommit();

        assertThat(outbox.rows).isEmpty();
        assertThat(cloud.deleteCalls).isEmpty();
    }

    @Test
    void aCloudinaryImageIsStoredWithItsPublicIdAsPath() {
        StoredImage stored = gateway.begin().store(IMAGE, "products");

        assertThat(stored.publicId()).isNotBlank();
        assertThat(stored.imagePath()).isEqualTo(stored.publicId());
        assertThat(stored.secureUrl()).startsWith("https://");
    }
}
