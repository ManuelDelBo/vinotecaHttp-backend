package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Subida de imagenes de producto: permisos, validacion de contenido y limpieza. */
class ProductImageIntegrationTest extends AbstractHttpIntegrationTest {

    @Value("${app.upload.dir}")
    private String uploadDir;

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
    void firstImageIsThePrincipalOne_andIsServedPublicly() throws Exception {
        String productId = newProductId();
        String admin = adminToken();

        String body = upload(admin, productId, png("uno.png"), jpeg("dos.jpg"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].principal").value(true))
                .andExpect(jsonPath("$[1].principal").value(false))
                .andReturn().getResponse().getContentAsString();

        String imagePath = JsonPath.read(body, "$[0].imagePath");

        // El archivo se guardo con un nombre generado, no con el del cliente.
        assertThat(imagePath).startsWith("products/").doesNotContain("uno");
        assertThat(Files.exists(Paths.get(uploadDir).resolve(imagePath))).isTrue();

        // Y se sirve sin iniciar sesion.
        mockMvc.perform(get("/uploads/" + imagePath)).andExpect(status().isOk());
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
    void ifOneFileIsInvalid_noneIsStored_andNoFileIsLeftOnDisk() throws Exception {
        String productId = newProductId();
        long filesBefore = filesOnDisk();

        upload(adminToken(), productId,
                png("buena.png"),
                new MockMultipartFile("files", "mala.png", "image/png", "no soy una imagen".getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isBadRequest());

        assertThat(imageCountOf(productId)).isZero();
        assertThat(filesOnDisk()).isEqualTo(filesBefore);
    }

    // ------------------------------------------------------------- baja y principal

    @Test
    void deletingAnImage_removesTheFile_andPromotesTheNextOne() throws Exception {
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

        assertThat(Files.exists(Paths.get(uploadDir).resolve(firstPath))).isFalse();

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

    private long filesOnDisk() throws IOException {
        Path products = Paths.get(uploadDir).resolve("products");
        if (!Files.exists(products)) {
            return 0;
        }
        try (Stream<Path> files = Files.list(products)) {
            return files.count();
        }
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
