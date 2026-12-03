package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import com.utn.corralon.features.imageStorage.FakeImageStorage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Subida de imagenes de producto: permisos, validacion de contenido y limpieza. */
class ProductImageIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired
    private FakeImageStorage cloud;

    // ------------------------------------------------------------- permisos

    @Test
    void onlyStaffWithPermission_canUploadImages() throws Exception {
        String productId = newProductId();
        String customer = registerCustomer();

        upload(null, productId, png("a.png")).andExpect(status().isUnauthorized());
        upload(customer, productId, png("a.png")).andExpect(status().isForbidden());

        upload(adminToken(), productId, png("a.png"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$", hasSize(1)));
    }

    // ------------------------------------------------------------- contenido

    @Test
    void firstImageIsThePrincipalOne_andIsPublishedFromCloudinary() throws Exception {
        String productId = newProductId();
        String admin = adminToken();

        String body = upload(admin, productId, png("uno.png"), jpeg("dos.jpg"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].principal").value(true))
                .andExpect(jsonPath("$[1].principal").value(false))
                .andExpect(jsonPath("$[0].url", startsWith("https://res.cloudinary.com/")))
                .andReturn().getResponse().getContentAsString();

        String imagePath = JsonPath.read(body, "$[0].imagePath");

        // El recurso se guardo con un identificador generado, no con el nombre del cliente.
        assertThat(imagePath).contains("/products/").doesNotContain("uno");
        assertThat(cloud.live).containsKey(imagePath);

        // La aplicacion ya no sirve archivos propios.
        mockMvc.perform(get("/uploads/products/cualquiera.png")).andExpect(status().isUnauthorized());
    }

    @Test
    void aFileThatIsNotAnImage_isRejected_evenWithAnImageNameAndType() throws Exception {
        String productId = newProductId();

        MockMultipartFile disguised = new MockMultipartFile(
                "files", "falso.png", "image/png", "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8));

        upload(adminToken(), productId, disguised).andExpect(status().isBadRequest());

        assertThat(imageCountOf(productId)).isZero();
    }

    @Test
    void wrongExtensionOrType_isRejected() throws Exception {
        String productId = newProductId();
        String admin = adminToken();

        upload(admin, productId, new MockMultipartFile("files", "doc.pdf", "application/pdf", pngBytes()))
                .andExpect(status().isBadRequest());
        upload(admin, productId, new MockMultipartFile("files", "sin-extension", "image/png", pngBytes()))
                .andExpect(status().isBadRequest());
        upload(admin, productId, new MockMultipartFile("files", "imagen.gif", "image/gif", pngBytes()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void anEmptyOrOversizedFile_isRejected() throws Exception {
        String productId = newProductId();
        String admin = adminToken();

        upload(admin, productId, new MockMultipartFile("files", "vacia.png", "image/png", new byte[0]))
                .andExpect(status().isBadRequest());

        byte[] big = new byte[5 * 1024 * 1024 + 1];
        System.arraycopy(pngBytes(), 0, big, 0, pngBytes().length);
        upload(admin, productId, new MockMultipartFile("files", "grande.png", "image/png", big))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aProductAcceptsAtMostFiveImages() throws Exception {
        String productId = newProductId();
        String admin = adminToken();

        upload(admin, productId, png("1.png"), png("2.png"), png("3.png"), png("4.png"), png("5.png"))
                .andExpect(status().isCreated());
        upload(admin, productId, png("6.png")).andExpect(status().isBadRequest());

        assertThat(imageCountOf(productId)).isEqualTo(5);
    }

    @Test
    void ifOneFileIsInvalid_nothingIsUploaded() throws Exception {
        String productId = newProductId();
        int uploadsBefore = cloud.storeCalls;

        upload(adminToken(), productId,
                png("buena.png"),
                new MockMultipartFile("files", "mala.png", "image/png", "no soy una imagen".getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isBadRequest());

        assertThat(imageCountOf(productId)).isZero();
        assertThat(cloud.storeCalls).isEqualTo(uploadsBefore);
    }

    // ------------------------------------------------------------- baja y principal

    @Test
    void deletingAnImage_removesTheResource_andPromotesTheNextOne() throws Exception {
        String productId = newProductId();
        String admin = adminToken();

        String body = upload(admin, productId, png("a.png"), png("b.png"))
                .andReturn().getResponse().getContentAsString();
        String firstId = JsonPath.read(body, "$[0].externalId");
        String secondId = JsonPath.read(body, "$[1].externalId");
        String firstPath = JsonPath.read(body, "$[0].imagePath");

        mockMvc.perform(delete("/api/products/{p}/images/{i}", productId, firstId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNoContent());

        assertThat(cloud.live).doesNotContainKey(firstPath);

        mockMvc.perform(get("/api/products/{p}/images", productId).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].externalId").value(secondId))
                .andExpect(jsonPath("$[0].principal").value(true));
    }

    @Test
    void settingThePrincipal_requiresPermission_andMovesTheMark() throws Exception {
        String productId = newProductId();
        String admin = adminToken();

        String body = upload(admin, productId, png("a.png"), png("b.png"))
                .andReturn().getResponse().getContentAsString();
        String secondId = JsonPath.read(body, "$[1].externalId");

        mockMvc.perform(patch("/api/products/{p}/images/{i}/principal", productId, secondId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(registerCustomer())))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/products/{p}/images/{i}/principal", productId, secondId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.principal").value(true));
    }

    @Test
    void uploadingToAMissingProduct_isNotFound() throws Exception {
        upload(adminToken(), UUID.randomUUID().toString(), png("a.png")).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------- helpers

    private String newProductId() {
        return productOf(createVariant(1)).getExternalId().toString();
    }

    private ResultActions upload(String token, String productId, MockMultipartFile... files) throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/products/{p}/images", productId);
        for (MockMultipartFile file : files) {
            request.file(file);
        }
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, bearer(token));
        }
        return mockMvc.perform(request);
    }

    private long imageCountOf(String productId) throws Exception {
        String body = mockMvc.perform(get("/api/products/{p}/images", productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken())))
                .andReturn().getResponse().getContentAsString();
        return ((List<?>) JsonPath.read(body, "$")).size();
    }

    private static MockMultipartFile png(String name) throws IOException {
        return new MockMultipartFile("files", name, "image/png", pngBytes());
    }

    private static MockMultipartFile jpeg(String name) throws IOException {
        return new MockMultipartFile("files", name, "image/jpeg", encode("jpg"));
    }

    private static byte[] pngBytes() throws IOException {
        return encode("png");
    }

    private static byte[] encode(String format) throws IOException {
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, format, out);
        return out.toByteArray();
    }
}
