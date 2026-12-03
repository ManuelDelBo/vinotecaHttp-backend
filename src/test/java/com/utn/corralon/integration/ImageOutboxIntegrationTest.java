package com.utn.corralon.integration;

import com.utn.corralon.exception.BadRequestException;
import com.utn.corralon.exception.BusinessRuleException;
import com.utn.corralon.exception.ImageStorageUnavailableException;
import com.utn.corralon.features.campaign.entity.CampaignEntity;
import com.utn.corralon.features.campaign.repository.CampaignRepository;
import com.utn.corralon.features.campaign.service.CampaignService;
import com.utn.corralon.features.imageStorage.FakeImageStorage;
import com.utn.corralon.features.imageStorage.model.PendingReason;
import com.utn.corralon.features.imageStorage.pending.CloudinaryPendingDeletionEntity;
import com.utn.corralon.features.imageStorage.pending.CloudinaryPendingDeletionRepository;
import com.utn.corralon.features.imageStorage.pending.JpaDeletionOutbox;
import com.utn.corralon.features.imageStorage.pending.PendingDeletionRetryService;
import com.utn.corralon.features.productImage.entity.ProductImageEntity;
import com.utn.corralon.features.productImage.repository.ProductImageRepository;
import com.utn.corralon.features.productImage.service.ProductImageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

/**
 * Interrupciones, fallos y concurrencia con MySQL real y Cloudinary FALSO. Una "interrupcion" se simula con un
 * {@link Error}: no lo atrapa ningun manejo de errores, asi que despues no corre ninguna compensacion, como si el proceso
 * hubiera muerto. Invariante que se comprueba: todo recurso vivo esta referenciado o tiene una fila abierta, y ningun
 * recurso referenciado se borra.
 */
class ImageOutboxIntegrationTest extends AbstractMySqlIntegrationTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};

    static class SimulatedCrash extends Error {
    }

    @MockitoSpyBean
    private JpaDeletionOutbox outbox;

    @Autowired
    private FakeImageStorage cloud;

    @Autowired
    private CampaignService campaignService;

    @Autowired
    private ProductImageService productImageService;

    @Autowired
    private PendingDeletionRetryService retryService;

    @Autowired
    private CampaignRepository campaigns;

    @Autowired
    private ProductImageRepository images;

    @Autowired
    private CloudinaryPendingDeletionRepository pendings;

    @Autowired
    private JdbcTemplate jdbc;

    private CampaignEntity campaign;

    @BeforeEach
    void seed() {
        // La base es compartida entre pruebas: sin pendientes ni referencias de nube de pruebas anteriores.
        cloud.reset();
        pendings.deleteAll();
        jdbc.update("DELETE FROM product_images WHERE public_id IS NOT NULL");
        jdbc.update("UPDATE campaigns SET cover_image_path = NULL, cover_public_id = NULL, cover_secure_url = NULL");

        campaign = campaigns.save(CampaignEntity.builder()
                .name("Outbox").slug("outbox-" + System.nanoTime())
                .startAt(LocalDateTime.of(2030, 1, 1, 0, 0)).endAt(LocalDateTime.of(2030, 2, 1, 0, 0))
                .build());
    }

    // ------------------------------------------------------------- interrupciones al borrar

    @Test
    void interruptedRightAfterTheCommit_theDeletionIsAlreadyRecordedAndTheRetryDoesIt() {
        String first = replaceCover();
        doThrow(new SimulatedCrash()).when(outbox).claimFirstAttempt(first);

        assertThatThrownBy(this::replaceCover).isInstanceOf(SimulatedCrash.class);

        // El cambio quedo confirmado y, en la misma transaccion, el borrado pendiente.
        assertThat(currentCover()).isNotNull().isNotEqualTo(first);
        assertThat(pending(first).getReason()).isEqualTo(PendingReason.DELETE_FAILED);
        assertThat(pending(first).getCompletedAt()).isNull();
        assertThat(cloud.live).containsKey(first);

        reset(outbox);
        assertThat(retryService.retryDue().completed()).isEqualTo(1);
        assertThat(cloud.live).containsOnlyKeys(currentCover());
        assertNothingLost();
    }

    @Test
    void interruptedDuringTheDeletion_theRetryTakesItAgainAfterTheWait() {
        String first = replaceCover();
        cloud.crashOnDelete = new SimulatedCrash();

        assertThatThrownBy(() -> campaignService.removeCover(campaign.getExternalId())).isInstanceOf(SimulatedCrash.class);

        assertThat(currentCover()).isNull();
        assertThat(pending(first).getCompletedAt()).isNull();
        assertThat(pending(first).getAttempts()).isEqualTo(1);

        cloud.crashOnDelete = null;
        assertThat(retryService.retryDue().completed()).isZero();
        age();
        assertThat(retryService.retryDue().completed()).isEqualTo(1);
        assertThat(cloud.live).isEmpty();
    }

    @Test
    void ifTheDeletionCannotBeRecorded_theChangeDoesNotHappen() {
        String first = replaceCover();
        doThrow(new IllegalStateException("outbox caido")).when(outbox).enqueueDeletion(anyString());

        assertThatThrownBy(() -> campaignService.removeCover(campaign.getExternalId()))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(this::replaceCover).isInstanceOf(IllegalStateException.class);

        assertThat(currentCover()).isEqualTo(first);
        assertThat(cloud.live).containsOnlyKeys(first);
        assertNothingLost();
    }

    @Test
    void interruptedAfterDeletingAProductImage_theRowIsGoneAndTheDeletionRecorded() {
        UUID product = newProduct();
        productImageService.upload(product, files(2));
        ProductImageEntity victim = imagesOf(product).get(0);
        doThrow(new SimulatedCrash()).when(outbox).claimFirstAttempt(victim.getPublicId());

        assertThatThrownBy(() -> productImageService.delete(product, victim.getExternalId()))
                .isInstanceOf(SimulatedCrash.class);

        assertThat(imagesOf(product)).hasSize(1).allMatch(ProductImageEntity::isPrincipal);
        assertThat(pending(victim.getPublicId()).getCompletedAt()).isNull();

        reset(outbox);
        assertThat(retryService.retryDue().completed()).isEqualTo(1);
        assertNothingLost();
    }

    // ------------------------------------------------------------- subida correcta y base fallida

    @Test
    void interruptedBetweenTheUploadAndTheSave_theUploadIsRecordedAndDeletedAfterTheGracePeriod() {
        String first = replaceCover();
        doThrow(new SimulatedCrash()).when(outbox).confirmUpload(anyString());

        assertThatThrownBy(this::replaceCover).isInstanceOf(SimulatedCrash.class);

        assertThat(currentCover()).isEqualTo(first);
        assertThat(cloud.live).hasSize(2);
        assertNothingLost();

        // Una subida recien hecha podria estar todavia por guardarse: no se toca.
        reset(outbox);
        assertThat(retryService.retryDue()).isEqualTo(new PendingDeletionRetryService.Summary(0, 0, 0));

        age();
        assertThat(retryService.retryDue().completed()).isEqualTo(1);
        assertThat(cloud.live).containsOnlyKeys(first);
    }

    @Test
    void ifTheSaveFails_theUploadIsUndoneAtOnce() {
        String first = replaceCover();
        doThrow(new IllegalStateException("db caida")).when(outbox).confirmUpload(anyString());

        assertThatThrownBy(this::replaceCover).isInstanceOf(IllegalStateException.class);

        assertThat(currentCover()).isEqualTo(first);
        assertThat(cloud.live).containsOnlyKeys(first);
        assertThat(openPendings()).isEmpty();
    }

    @Test
    void ifTheCommitFails_theUploadIsUndoneAndNothingChanges() {
        String first = replaceCover();
        failAroundTheCommit(false);

        assertThatThrownBy(this::replaceCover).hasMessageContaining("fallo en el commit");

        assertThat(currentCover()).isEqualTo(first);
        assertThat(cloud.live).containsOnlyKeys(first);
        assertThat(openPendings()).isEmpty();
    }

    @Test
    void ifTheCommitSucceedsButStillReportsAnError_theReferencedUploadIsNotDeleted() {
        String first = replaceCover();
        failAroundTheCommit(true);

        assertThatThrownBy(this::replaceCover).hasMessageContaining("fallo en el commit");

        String saved = currentCover();
        assertThat(saved).isNotEqualTo(first);
        assertThat(cloud.live).containsKey(saved);
        assertNothingLost();

        reset(outbox);
        retryService.retryDue();
        assertThat(cloud.live).containsOnlyKeys(saved);
    }

    @Test
    void ifTheRetryTookTheUploadFirst_theSaveIsRejected() {
        String first = replaceCover();
        doAnswer(invocation -> {
            outbox.claimFirstAttempt(invocation.getArgument(0));
            return invocation.callRealMethod();
        }).when(outbox).confirmUpload(anyString());

        assertThatThrownBy(this::replaceCover).isInstanceOf(ImageStorageUnavailableException.class);

        assertThat(currentCover()).isEqualTo(first);
        assertNothingLost();

        reset(outbox);
        age();
        retryService.retryDue();
        assertThat(cloud.live).containsOnlyKeys(first);
    }

    @Test
    void interruptedWhileUploadingSeveralProductImages_allOfThemAreRecorded() {
        UUID product = newProduct();
        cloud.afterStore = publicId -> {
            if (cloud.storeCalls == 2) {
                throw new SimulatedCrash();
            }
        };

        assertThatThrownBy(() -> productImageService.upload(product, files(3))).isInstanceOf(SimulatedCrash.class);

        assertThat(imagesOf(product)).isEmpty();
        assertThat(cloud.live).hasSize(2);
        assertNothingLost();

        age();
        assertThat(retryService.retryDue().completed()).isEqualTo(2);
        assertThat(cloud.live).isEmpty();
    }

    // ------------------------------------------------------------- referencias

    @Test
    void aReferencedResourceIsNeverDeleted() {
        String cover = replaceCover();
        UUID product = newProduct();
        productImageService.upload(product, files(1));
        String productImage = imagesOf(product).get(0).getPublicId();
        transaction().executeWithoutResult(tx -> {
            outbox.enqueueDeletion(cover);
            outbox.enqueueDeletion(productImage);
        });

        assertThat(retryService.retryDue()).isEqualTo(new PendingDeletionRetryService.Summary(0, 0, 2));

        assertThat(cloud.live).containsOnlyKeys(cover, productImage);
        assertThat(cloud.deleteCalls).isEmpty();
        assertThat(pending(cover).getCompletedAt()).isNull();
        assertThat(pending(cover).getLastError()).startsWith("EN USO");
    }

    @Test
    void anEditThatReadTheRowBeforeAReplacementDoesNotRestoreTheOldCover() {
        replaceCover();

        String replacement = transaction().execute(tx -> {
            CampaignEntity stale = campaigns.findById(campaign.getId()).orElseThrow();
            String saved = CompletableFuture.supplyAsync(this::replaceCover).orTimeout(20, TimeUnit.SECONDS).join();
            stale.setName("Renombrada");
            return saved;
        });

        assertThat(currentCover()).isEqualTo(replacement);
        assertThat(campaigns.findById(campaign.getId()).orElseThrow().getName()).isEqualTo("Renombrada");
        assertNothingLost();
    }

    // ------------------------------------------------------------- concurrencia

    @Test
    void simultaneousCoverReplacementsLeaveOnlyTheReferencedResource() throws Exception {
        replaceCover();

        for (int round = 0; round < 5; round++) {
            // Todos suben antes de que ninguno guarde: es el peor caso.
            startSavingTogether(4);

            List<Throwable> errors = runTogether(IntStream.range(0, 4)
                    .<Runnable>mapToObj(i -> this::replaceCover).toList());

            assertThat(errors).isEmpty();
            assertThat(cloud.live).containsOnlyKeys(currentCover());
            assertThat(openPendings()).isEmpty();
        }
    }

    @Test
    void simultaneousReplaceAndRemoveStayConsistent() throws Exception {
        for (int round = 0; round < 8; round++) {
            cloud.afterStore = publicId -> { };
            replaceCover();

            List<Throwable> errors = runTogether(List.of(
                    this::replaceCover,
                    () -> campaignService.removeCover(campaign.getExternalId()),
                    this::replaceCover));

            assertThat(errors).isEmpty();
            String cover = currentCover();
            assertThat(cloud.live.keySet()).containsExactlyElementsOf(cover == null ? List.of() : List.of(cover));
            assertThat(openPendings()).isEmpty();
        }
    }

    @Test
    void simultaneousReplacementsWithFailedDeletionsRecordEveryReplacedCover() throws Exception {
        replaceCover();
        cloud.failAllDeletes = true;
        startSavingTogether(4);

        assertThat(runTogether(IntStream.range(0, 4).<Runnable>mapToObj(i -> this::replaceCover).toList())).isEmpty();

        assertThat(cloud.live).hasSize(5);
        assertThat(openPendings()).hasSize(4).extracting(CloudinaryPendingDeletionEntity::getPublicId)
                .doesNotContain(currentCover());
        assertNothingLost();
    }

    @Test
    void simultaneousUploadsRespectTheLimitAndASinglePrincipal() throws Exception {
        UUID product = newProduct();
        startSavingTogether(8);

        List<Throwable> errors = runTogether(IntStream.range(0, 4)
                .<Runnable>mapToObj(i -> () -> productImageService.upload(product, files(2))).toList());

        assertThat(errors).hasSize(2).allMatch(BadRequestException.class::isInstance);
        List<ProductImageEntity> saved = imagesOf(product);
        assertThat(saved).hasSize(4);
        assertThat(saved).filteredOn(ProductImageEntity::isPrincipal).hasSize(1);
        assertThat(cloud.live.keySet())
                .containsExactlyInAnyOrderElementsOf(saved.stream().map(ProductImageEntity::getPublicId).toList());
        assertThat(openPendings()).isEmpty();
    }

    @Test
    void simultaneousDeletionsNeverLeaveAProductWithoutImages() throws Exception {
        for (int round = 0; round < 5; round++) {
            UUID product = newProduct();
            productImageService.upload(product, files(2));
            List<ProductImageEntity> both = imagesOf(product);

            List<Throwable> errors = runTogether(both.stream()
                    .<Runnable>map(image -> () -> productImageService.delete(product, image.getExternalId())).toList());

            assertThat(errors).singleElement().isInstanceOf(BusinessRuleException.class);
            assertThat(imagesOf(product)).singleElement().satisfies(image -> {
                assertThat(image.isPrincipal()).isTrue();
                assertThat(cloud.live).containsKey(image.getPublicId());
            });
            assertNothingLost();
        }
    }

    @Test
    void simultaneousRetriesDeleteEachResourceOnce() throws Exception {
        transaction().executeWithoutResult(tx ->
                IntStream.range(0, 6).forEach(i -> outbox.enqueueDeletion("vinoteca-dev/products/varios-" + i)));

        assertThat(runTogether(IntStream.range(0, 4).<Runnable>mapToObj(i -> retryService::retryDue).toList())).isEmpty();

        assertThat(cloud.deleteCalls).hasSize(6).doesNotHaveDuplicates();
        assertThat(openPendings()).isEmpty();
    }

    // ------------------------------------------------------------- helpers

    private String replaceCover() {
        campaignService.uploadCover(campaign.getExternalId(), file("file"));
        // Con reemplazos simultaneos puede ser la de otro hilo; las pruebas secuenciales ven la propia.
        return currentCover();
    }

    private String currentCover() {
        return jdbc.queryForObject("SELECT cover_public_id FROM campaigns WHERE id = ?", String.class, campaign.getId());
    }

    /** Las primeras {@code uploads} subidas se esperan entre si, para que todas lleguen juntas a guardar. */
    private void startSavingTogether(int uploads) {
        CountDownLatch latch = new CountDownLatch(uploads);
        cloud.afterStore = publicId -> {
            latch.countDown();
            try {
                latch.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        };
    }

    private List<Throwable> runTogether(List<Runnable> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Throwable>> futures = tasks.stream().map(task -> pool.submit(() -> {
                start.await();
                try {
                    task.run();
                    return (Throwable) null;
                } catch (Throwable ex) {
                    return ex;
                }
            })).toList();
            start.countDown();

            List<Throwable> errors = new ArrayList<>();
            for (Future<Throwable> future : futures) {
                Throwable error = future.get(60, TimeUnit.SECONDS);
                if (error != null) {
                    errors.add(error);
                }
            }
            return errors;
        } finally {
            pool.shutdownNow();
        }
    }

    /** Provoca un error justo antes del commit (no confirma) o justo despues (confirmado, pero el que llama ve error). */
    private void failAroundTheCommit(boolean afterCommitted) {
        doAnswer(invocation -> {
            Object result = invocation.callRealMethod();
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void beforeCommit(boolean readOnly) {
                    if (!afterCommitted) {
                        throw new IllegalStateException("fallo en el commit");
                    }
                }

                @Override
                public void afterCommit() {
                    if (afterCommitted) {
                        throw new IllegalStateException("fallo en el commit");
                    }
                }
            });
            return result;
        }).when(outbox).confirmUpload(anyString());
    }

    /** Todo recurso vivo en la nube esta referenciado o tiene una fila abierta. */
    private void assertNothingLost() {
        List<String> accounted = new ArrayList<>(jdbc.queryForList(
                "SELECT public_id FROM product_images WHERE public_id IS NOT NULL "
                        + "UNION SELECT cover_public_id FROM campaigns WHERE cover_public_id IS NOT NULL", String.class));
        // Lo referenciado tiene que existir.
        assertThat(cloud.live.keySet()).containsAll(accounted);
        openPendings().forEach(pending -> accounted.add(pending.getPublicId()));
        assertThat(accounted).containsAll(List.copyOf(cloud.live.keySet()));
    }

    private void age() {
        LocalDateTime past = LocalDateTime.now().minusDays(2);
        jdbc.update("UPDATE cloudinary_pending_deletions SET created_at = ?", past);
        jdbc.update("UPDATE cloudinary_pending_deletions SET last_attempt_at = ? WHERE last_attempt_at IS NOT NULL", past);
    }

    private CloudinaryPendingDeletionEntity pending(String publicId) {
        return pendings.findByPublicId(publicId).orElseThrow();
    }

    private List<CloudinaryPendingDeletionEntity> openPendings() {
        return pendings.findAll().stream().filter(pending -> pending.getCompletedAt() == null).toList();
    }

    private UUID newProduct() {
        return productOf(createVariant(1)).getExternalId();
    }

    private List<ProductImageEntity> imagesOf(UUID product) {
        return images.findByProductExternalIdOrderByPrincipalDescIdAsc(product);
    }

    private static MockMultipartFile file(String field) {
        return new MockMultipartFile(field, "imagen.png", "image/png", PNG);
    }

    private static List<MultipartFile> files(int count) {
        return IntStream.range(0, count).<MultipartFile>mapToObj(i -> file("files")).toList();
    }
}
