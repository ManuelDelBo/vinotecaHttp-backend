package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.features.imageStorage.FakeImageStorage;
import com.utn.corralon.features.imageStorage.model.PendingReason;
import com.utn.corralon.features.imageStorage.pending.CloudinaryPendingDeletionEntity;
import com.utn.corralon.features.imageStorage.pending.CloudinaryPendingDeletionRepository;
import com.utn.corralon.features.imageStorage.pending.DeletionOutbox;
import com.utn.corralon.features.imageStorage.pending.PendingDeletionRetryService;
import com.utn.corralon.features.productImage.entity.ProductImageEntity;
import com.utn.corralon.features.productImage.repository.ProductImageRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Imagenes de punta a punta con Cloudinary FALSO (sin red) y MySQL real: persistencia de public_id/secure_url,
 * compensacion, pendientes y reintento.
 */
class CloudinaryStorageIntegrationTest extends AbstractHttpIntegrationTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};

    @Autowired
    private FakeImageStorage cloud;

    @Autowired
    private ProductImageRepository images;

    @Autowired
    private CloudinaryPendingDeletionRepository pendings;

    @Autowired
    private DeletionOutbox outbox;

    @Autowired
    private PendingDeletionRetryService retryService;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void reset() {
        cloud.reset();
        pendings.deleteAll();
    }

    @Test
    void uploadedImagesPersistPublicIdAndSecureUrl_andTheCatalogPublishesTheSecureUrl() throws Exception {
        String product = newProductId();
        String admin = adminToken();

        String body = upload(admin, product, "a.png", "b.png")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].url", startsWith("https://res.cloudinary.com/")))
                .andExpect(jsonPath("$[0].principal").value(true))
                .andExpect(jsonPath("$[1].principal").value(false))
                .andReturn().getResponse().getContentAsString();

        ProductImageEntity first = imageById(JsonPath.read(body, "$[0].externalId"));
        assertThat(first.getPublicId()).startsWith("vinoteca-dev/products/").isEqualTo(first.getImagePath());
        assertThat(first.getSecureUrl()).isEqualTo(JsonPath.read(body, "$[0].url"));

        mockMvc.perform(get("/api/products/{p}", product))
                .andExpect(jsonPath("$.principalImagePath").value(first.getSecureUrl()));

        mockMvc.perform(delete("/api/products/{p}/images/{i}", product, first.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNoContent());

        assertThat(cloud.live).doesNotContainKey(first.getPublicId()).hasSize(1);
        assertThat(openPendings()).isEmpty();
    }

    @Test
    void aFailedMultipleUploadPersistsNothingAndUndoesTheUploads() throws Exception {
        String product = newProductId();
        long before = images.count();
        cloud.failStoreOnCall = 3;

        upload(adminToken(), product, "a.png", "b.png", "c.png").andExpect(status().isBadGateway());

        assertThat(images.count()).isEqualTo(before);
        assertThat(cloud.live).isEmpty();
        // Solo queda la subida que fallo: no se sabe si llego a crearse.
        assertThat(openPendings()).singleElement()
                .satisfies(pending -> assertThat(pending.getReason()).isEqualTo(PendingReason.UPLOAD_COMPENSATION_FAILED));
    }

    @Test
    void ifTheUndoFailsThePendingSurvivesTheRollback() throws Exception {
        String product = newProductId();
        cloud.failStoreOnCall = 2;
        cloud.failAllDeletes = true;

        upload(adminToken(), product, "a.png", "b.png").andExpect(status().isBadGateway());

        assertThat(openPendings()).hasSize(2)
                .allSatisfy(pending -> assertThat(pending.getReason()).isEqualTo(PendingReason.UPLOAD_COMPENSATION_FAILED));
    }

    @Test
    void aFailedDeletionKeepsTheBusinessChange_isRegistered_andIsRetriedWithBackoff() throws Exception {
        String product = newProductId();
        String admin = adminToken();
        String body = upload(admin, product, "a.png", "b.png").andReturn().getResponse().getContentAsString();
        ProductImageEntity first = imageById(JsonPath.read(body, "$[0].externalId"));
        cloud.failAllDeletes = true;

        mockMvc.perform(delete("/api/products/{p}/images/{i}", product, first.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNoContent());

        assertThat(images.findById(first.getId())).isEmpty();
        CloudinaryPendingDeletionEntity pending = pendings.findByPublicId(first.getPublicId()).orElseThrow();
        assertThat(pending.getReason()).isEqualTo(PendingReason.DELETE_FAILED);
        // El intento inmediato cuenta como el primero.
        assertThat(pending.getAttempts()).isEqualTo(1);
        assertThat(pending.getCompletedAt()).isNull();
        assertThat(pending.getLastError()).contains("ImageStorageUnavailableException");

        // Todavia no paso la espera: no se vuelve a intentar.
        assertThat(retryService.retryDue()).isEqualTo(new PendingDeletionRetryService.Summary(0, 0, 0));

        agePendings();
        assertThat(retryService.retryDue()).isEqualTo(new PendingDeletionRetryService.Summary(0, 1, 0));
        assertThat(pendings.findByPublicId(first.getPublicId()).orElseThrow().getAttempts()).isEqualTo(2);

        cloud.failAllDeletes = false;
        agePendings();
        assertThat(retryService.retryDue()).isEqualTo(new PendingDeletionRetryService.Summary(1, 0, 0));

        pending = pendings.findByPublicId(first.getPublicId()).orElseThrow();
        assertThat(pending.getCompletedAt()).isNotNull();
        assertThat(pending.getAttempts()).isEqualTo(3);
        assertThat(cloud.live).doesNotContainKey(first.getPublicId());
    }

    @Test
    void aPendingCanOnlyBeClaimedOnce() {
        enqueue("vinoteca-dev/products/uno");
        CloudinaryPendingDeletionEntity pending = pendings.findByPublicId("vinoteca-dev/products/uno").orElseThrow();
        LocalDateTime now = LocalDateTime.now();

        assertThat(pendings.claim(pending.getId(), 0, now.minusMinutes(5), now)).isEqualTo(1);
        assertThat(pendings.claim(pending.getId(), 0, now.minusMinutes(5), now)).isZero();
        assertThat(outbox.claimFirstAttempt("vinoteca-dev/products/uno")).isFalse();
    }

    @Test
    void recordingTheSameResourceAgainReopensItsRow() {
        enqueue("vinoteca-dev/products/dos");
        assertThat(retryService.retryDue()).isEqualTo(new PendingDeletionRetryService.Summary(1, 0, 0));

        enqueue("vinoteca-dev/products/dos");

        assertThat(pendings.count()).isEqualTo(1);
        CloudinaryPendingDeletionEntity reopened = pendings.findByPublicId("vinoteca-dev/products/dos").orElseThrow();
        assertThat(reopened.getCompletedAt()).isNull();
        assertThat(reopened.getAttempts()).isZero();

        assertThat(outbox.claimFirstAttempt("vinoteca-dev/products/dos")).isTrue();
        outbox.markFailed("vinoteca-dev/products/dos", 1, "y".repeat(900));
        assertThat(pendings.findByPublicId("vinoteca-dev/products/dos").orElseThrow().getLastError()).hasSize(500);
    }

    @Test
    void aResourceStillInUseIsNeverDeletedByTheRetry() throws Exception {
        String product = newProductId();
        String body = upload(adminToken(), product, "a.png").andReturn().getResponse().getContentAsString();
        String publicId = imageById(JsonPath.read(body, "$[0].externalId")).getPublicId();
        enqueue(publicId);

        assertThat(retryService.retryDue()).isEqualTo(new PendingDeletionRetryService.Summary(0, 0, 1));

        assertThat(cloud.live).containsKey(publicId);
        assertThat(cloud.deleteCalls).isEmpty();
        assertThat(pendings.findByPublicId(publicId).orElseThrow().getCompletedAt()).isNull();
    }

    @Test
    void campaignCoversAreReplacedAndRemovedSafely() throws Exception {
        String admin = adminToken();
        String slug = "portada-" + shortId();
        String campaign = JsonPath.read(mockMvc.perform(post("/api/campaigns")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Portada", "slug": "%s", "startAt": "2030-01-01T00:00:00", "endAt": "2030-02-01T00:00:00"}
                                """.formatted(slug)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");

        String first = JsonPath.read(uploadCover(admin, campaign)
                .andExpect(jsonPath("$.coverImageUrl", startsWith("https://res.cloudinary.com/")))
                .andReturn().getResponse().getContentAsString(), "$.coverImageUrl");

        // Si la nueva subida falla, la portada anterior queda intacta.
        cloud.failStoreOnCall = cloud.storeCalls + 1;
        uploadCover(admin, campaign).andExpect(status().isBadGateway());
        mockMvc.perform(get("/api/campaigns/" + campaign).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(jsonPath("$.coverImageUrl").value(first));
        assertThat(cloud.live).hasSize(1);

        uploadCover(admin, campaign).andExpect(status().isOk());
        assertThat(cloud.live).hasSize(1);

        mockMvc.perform(delete("/api/campaigns/{id}/cover", campaign).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(jsonPath("$.coverImageUrl").doesNotExist());
        assertThat(cloud.live).isEmpty();
    }

    // ------------------------------------------------------------- helpers

    private void enqueue(String publicId) {
        transaction().executeWithoutResult(tx -> outbox.enqueueDeletion(publicId));
    }

    private List<CloudinaryPendingDeletionEntity> openPendings() {
        return pendings.findAll().stream().filter(pending -> pending.getCompletedAt() == null).toList();
    }

    private void agePendings() {
        jdbc.update("UPDATE cloudinary_pending_deletions SET last_attempt_at = ? WHERE last_attempt_at IS NOT NULL",
                LocalDateTime.now().minusDays(2));
    }

    private String newProductId() {
        return productOf(createVariant(1)).getExternalId().toString();
    }

    private ProductImageEntity imageById(String externalId) {
        List<ProductImageEntity> all = images.findAll();
        return all.stream().filter(image -> image.getExternalId().toString().equals(externalId)).findFirst().orElseThrow();
    }

    private ResultActions upload(String token, String product, String... names) throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/products/{p}/images", product);
        for (String name : names) {
            request.file(new MockMultipartFile("files", name, "image/png", PNG));
        }
        request.header(HttpHeaders.AUTHORIZATION, bearer(token));
        return mockMvc.perform(request);
    }

    private ResultActions uploadCover(String token, String campaign) throws Exception {
        return mockMvc.perform(multipart("/api/campaigns/{id}/cover", campaign)
                .file(new MockMultipartFile("file", "portada.png", "image/png", PNG))
                .header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }
}
