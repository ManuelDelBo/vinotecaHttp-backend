package com.utn.corralon.integration;

import com.utn.corralon.features.campaign.entity.CampaignEntity;
import com.utn.corralon.features.campaign.repository.CampaignRepository;
import com.utn.corralon.features.imageStorage.FakeImageStorage;
import com.utn.corralon.features.imageStorage.ImageStorageGateway;
import com.utn.corralon.features.imageStorage.pending.CloudinaryPendingDeletionEntity;
import com.utn.corralon.features.imageStorage.pending.CloudinaryPendingDeletionRepository;
import com.utn.corralon.features.imageStorage.pending.DeletionOutbox;
import com.utn.corralon.features.imageStorage.migration.ImageMigrationRepository;
import com.utn.corralon.features.imageStorage.migration.ImageMigrationService;
import com.utn.corralon.features.imageStorage.migration.ImageUrlVerifier;
import com.utn.corralon.features.imageStorage.migration.MigrationModels.Mode;
import com.utn.corralon.features.imageStorage.migration.MigrationModels.Report;
import com.utn.corralon.features.imageStorage.migration.MigrationModels.Status;
import com.utn.corralon.features.productImage.entity.ProductImageEntity;
import com.utn.corralon.features.productImage.repository.ProductImageRepository;
import com.utn.corralon.features.productImage.service.ImageFileSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Herramienta de migracion contra MySQL real, con Cloudinary y verificacion de URL FALSOS. */
class ImageMigrationIntegrationTest extends AbstractMySqlIntegrationTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};

    @TempDir
    Path uploads;

    @Autowired
    private ImageMigrationRepository repository;

    @Autowired
    private ProductImageRepository images;

    @Autowired
    private CampaignRepository campaigns;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DeletionOutbox outbox;

    @Autowired
    private CloudinaryPendingDeletionRepository pendings;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private FakeImageStorage cloud;
    private ImageStorageGateway gateway;
    private boolean urlsRespond;
    private Runnable duringVerification;
    private ImageMigrationService service;
    private List<ProductImageEntity> productImages;
    private CampaignEntity campaign;

    @BeforeEach
    void seed() throws IOException {
        // La base de pruebas es compartida: la migracion recorre TODAS las filas, asi que se parte sin imagenes.
        images.deleteAll();
        jdbc.update("UPDATE campaigns SET cover_image_path = NULL, cover_public_id = NULL, cover_secure_url = NULL");

        cloud = new FakeImageStorage();
        pendings.deleteAll();
        gateway = new ImageStorageGateway(cloud, outbox);
        urlsRespond = true;
        duringVerification = () -> { };

        ImageUrlVerifier verifier = (url, bytes) -> {
            duringVerification.run();
            return new ImageUrlVerifier.Check(urlsRespond, urlsRespond ? "ok" : "HTTP 404");
        };
        service = new ImageMigrationService(repository, new ImageFileSupport(), uploads, "vinoteca-dev", cloud, verifier,
                gateway, outbox, transactionManager);

        Files.createDirectories(uploads.resolve("products"));
        Files.createDirectories(uploads.resolve("campaigns"));

        var variant = createVariant(1);
        var product = productOf(variant);
        productImages = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            String path = "products/img-" + i + ".png";
            Files.write(uploads.resolve(path), PNG);
            productImages.add(images.save(ProductImageEntity.builder()
                    .imagePath(path).principal(i == 1).product(product).build()));
        }

        Files.write(uploads.resolve("campaigns/portada.png"), PNG);
        campaign = campaigns.save(CampaignEntity.builder()
                .name("Migracion").slug("migracion-" + System.nanoTime())
                .coverImagePath("campaigns/portada.png")
                .startAt(LocalDateTime.of(2030, 1, 1, 0, 0)).endAt(LocalDateTime.of(2030, 2, 1, 0, 0))
                .build());
    }

    private Report run(Mode mode, int limit) {
        return service.run(mode, limit, result -> { });
    }

    @Test
    void dryRunReportsEverythingAndChangesNothing() throws IOException {
        Files.write(uploads.resolve("products/huerfana.png"), PNG);
        Files.write(uploads.resolve("products/.gitkeep"), new byte[0]);
        Files.delete(uploads.resolve("products/img-2.png"));

        Report report = run(Mode.DRY_RUN, 0);

        assertThat(report.count(Status.READY)).isEqualTo(3);
        assertThat(report.count(Status.MISSING_FILE)).isEqualTo(1);
        assertThat(report.count(Status.ORPHAN_FILE)).isEqualTo(1);
        assertThat(report.hasProblems()).isTrue();
        assertThat(cloud.storeCalls).isZero();
        assertThat(images.findAll()).allSatisfy(image -> assertThat(image.getPublicId()).isNull());
    }

    @Test
    void executeLinksEveryImageAndKeepsLocalPathsPrincipalAndUpdatedAt() {
        LocalDateTime updatedAt = campaigns.findById(campaign.getId()).orElseThrow().getUpdatedAt();

        Report report = run(Mode.EXECUTE, 0);

        assertThat(report.count(Status.MIGRATED)).isEqualTo(4);
        assertThat(report.hasProblems()).isFalse();

        for (ProductImageEntity before : productImages) {
            ProductImageEntity after = images.findById(before.getId()).orElseThrow();
            assertThat(after.getPublicId()).startsWith("vinoteca-dev/products/" + before.getExternalId() + "-");
            assertThat(after.getSecureUrl()).startsWith("https://");
            assertThat(after.getImagePath()).isEqualTo(before.getImagePath());
            assertThat(after.isPrincipal()).isEqualTo(before.isPrincipal());
            assertThat(Files.exists(uploads.resolve(before.getImagePath()))).isTrue();
        }

        CampaignEntity after = campaigns.findById(campaign.getId()).orElseThrow();
        assertThat(after.getCoverPublicId()).startsWith("vinoteca-dev/campaigns/" + campaign.getExternalId() + "-");
        assertThat(after.getCoverImagePath()).isEqualTo("campaigns/portada.png");
        assertThat(after.getUpdatedAt()).isEqualTo(updatedAt);

        assertThat(run(Mode.VERIFY, 0).count(Status.VERIFIED)).isEqualTo(4);
    }

    @Test
    void anInterruptedMigrationContinuesWithoutDuplicatingResources() {
        cloud.failStoreOnCall = 2;

        Report first = run(Mode.EXECUTE, 0);
        assertThat(first.count(Status.MIGRATED)).isEqualTo(3);
        assertThat(first.count(Status.UPLOAD_FAILED)).isEqualTo(1);

        Report second = run(Mode.EXECUTE, 0);
        assertThat(second.count(Status.ALREADY_MIGRATED)).isEqualTo(3);
        assertThat(second.count(Status.MIGRATED)).isEqualTo(1);
        assertThat(cloud.live).hasSize(4);

        int calls = cloud.storeCalls;
        assertThat(run(Mode.EXECUTE, 0).count(Status.ALREADY_MIGRATED)).isEqualTo(4);
        assertThat(cloud.storeCalls).isEqualTo(calls);
    }

    @Test
    void migratingEverythingAfterASingleImageLeavesThatImageUntouched() {
        run(Mode.EXECUTE, 1);
        ProductImageEntity first = images.findById(productImages.get(0).getId()).orElseThrow();
        assertThat(first.getPublicId()).isNotNull();
        int uploads = cloud.storeCalls;

        Report rest = run(Mode.EXECUTE, 0);

        assertThat(rest.count(Status.ALREADY_MIGRATED)).isEqualTo(1);
        assertThat(rest.count(Status.MIGRATED)).isEqualTo(3);
        assertThat(cloud.storeCalls).isEqualTo(uploads + 3);
        assertThat(cloud.deleteCalls).isEmpty();
        ProductImageEntity after = images.findById(first.getId()).orElseThrow();
        assertThat(after.getPublicId()).isEqualTo(first.getPublicId());
        assertThat(after.getSecureUrl()).isEqualTo(first.getSecureUrl());
        assertThat(after.getImagePath()).isEqualTo(first.getImagePath());
        assertThat(openPendings()).isEmpty();
    }

    @Test
    void theLimitMigratesOnlyThatMany() {
        assertThat(run(Mode.EXECUTE, 1).count(Status.MIGRATED)).isEqualTo(1);
        assertThat(cloud.live).hasSize(1);
    }

    @Test
    void ifTheUrlDoesNotRespondNothingIsSaved_andTheRetryReusesTheResource() {
        urlsRespond = false;

        assertThat(run(Mode.EXECUTE, 0).count(Status.VERIFY_FAILED)).isEqualTo(4);
        assertThat(images.findAll()).allSatisfy(image -> assertThat(image.getPublicId()).isNull());

        urlsRespond = true;
        assertThat(run(Mode.EXECUTE, 0).count(Status.MIGRATED)).isEqualTo(4);
        assertThat(cloud.live).hasSize(4);
    }

    @Test
    void ifARecordDisappearsWhileUploadingItsResourceIsDiscarded() {
        ProductImageEntity first = productImages.get(0);
        duringVerification = () -> {
            if (images.existsById(first.getId())) {
                images.deleteById(first.getId());
            }
        };

        Report report = run(Mode.EXECUTE, 1);

        assertThat(report.count(Status.CHANGED)).isEqualTo(1);
        assertThat(cloud.live).isEmpty();
        assertThat(openPendings()).isEmpty();
    }

    @Test
    void everyMigratedResourceHasItsUploadRecordClosed() {
        run(Mode.EXECUTE, 0);

        assertThat(pendings.count()).isEqualTo(4);
        assertThat(openPendings()).isEmpty();
    }

    @Test
    void anInterruptionBetweenUploadAndLinkLeavesTheUploadRecorded_andRunningAgainReusesIt() {
        duringVerification = () -> {
            throw new AssertionError("proceso interrumpido");
        };

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> run(Mode.EXECUTE, 1)).isInstanceOf(AssertionError.class);

        assertThat(openPendings()).extracting(CloudinaryPendingDeletionEntity::getPublicId)
                .containsExactlyElementsOf(cloud.live.keySet());

        duringVerification = () -> { };
        assertThat(run(Mode.EXECUTE, 0).count(Status.MIGRATED)).isEqualTo(4);
        assertThat(cloud.live).hasSize(4);
        assertThat(openPendings()).isEmpty();
    }

    @Test
    void aResourceBeingDiscardedIsNotLinked() {
        // El reintento de pendientes toma la subida justo antes de enlazarla.
        duringVerification = () -> cloud.live.keySet().forEach(outbox::claimFirstAttempt);

        Report report = run(Mode.EXECUTE, 1);

        assertThat(report.count(Status.DB_FAILED)).isEqualTo(1);
        assertThat(images.findAll()).allSatisfy(image -> assertThat(image.getPublicId()).isNull());

        duringVerification = () -> { };
        assertThat(run(Mode.EXECUTE, 1).count(Status.UPLOAD_FAILED)).isEqualTo(1);
    }

    private List<CloudinaryPendingDeletionEntity> openPendings() {
        return pendings.findAll().stream().filter(pending -> pending.getCompletedAt() == null).toList();
    }

    @Test
    void severalFailuresInARowStopTheRun() throws IOException {
        var product = productOf(createVariant(1));
        for (int i = 0; i < 4; i++) {
            Files.write(uploads.resolve("products/extra-" + i + ".png"), PNG);
            images.save(ProductImageEntity.builder().imagePath("products/extra-" + i + ".png").product(product).build());
        }
        // Cada llamada falla.
        FakeImageStorage down = new FakeImageStorage() {
            @Override
            public com.utn.corralon.features.imageStorage.model.StoredImage storeAs(
                    com.utn.corralon.features.imageStorage.model.ValidatedImage image, String publicId) {
                throw new IllegalStateException("sin red");
            }
        };
        ImageMigrationService broken = new ImageMigrationService(repository, new ImageFileSupport(), uploads,
                "vinoteca-dev", down, (url, bytes) -> new ImageUrlVerifier.Check(true, "ok"), gateway, outbox,
                transactionManager);

        Report report = broken.run(Mode.EXECUTE, 0, result -> { });

        assertThat(report.count(Status.UPLOAD_FAILED)).isEqualTo(5);
        assertThat(report.abortedReason()).isNotNull();
    }
}
