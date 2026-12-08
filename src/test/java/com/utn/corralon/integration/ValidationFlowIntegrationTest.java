package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.features.auth.CredentialsRepository;
import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.user.dto.UserRequestDTO;
import com.utn.corralon.features.user.service.IUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * VAL-01 y VAL-02 de punta a punta: peticiones HTTP contra la aplicacion
 * completa (filtros de seguridad, JWT, validacion, servicios y base real).
 */
class ValidationFlowIntegrationTest extends AbstractMySqlIntegrationTest {

    private static final String PASSWORD = "clave-segura-1";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private IUserService userService;

    @Autowired
    private CredentialsRepository credentialsRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .build();
    }

    // ---------- VAL-02 ----------

    @Test
    void register_alwaysCreatesACustomer_andTheAccountCanLogInOnceVerified() throws Exception {
        // Email con punto antes de la arroba: antes lo rechazaba la entidad con un 500.
        String email = "ana.lopez-" + shortId() + "@test.com";

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Ana",
                                  "lastName": "Lopez",
                                  "email": "%s",
                                  "password": "%s",
                                  "birthDate": "1990-05-20",
                                  "role": "ROLE_ADMIN"
                                }
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.roles[0]").value("ROLE_CUSTOMER"))
                // La cuenta queda pendiente de verificar su correo: el registro no entrega token.
                .andExpect(jsonPath("$.token").doesNotExist());

        assertThat(rolesOf(email)).containsExactly(Roles.ROLE_CUSTOMER);

        // Pendiente: todavia no puede iniciar sesion.
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, PASSWORD)))
                .andExpect(status().isForbidden());

        // Verificado el correo (la verificacion real se prueba en EmailVerificationIntegrationTest), ingresa.
        transaction().executeWithoutResult(status -> {
            var user = userRepository.findByEmail(email).orElseThrow();
            user.setEmailVerifiedAt(java.time.LocalDateTime.now());
            userRepository.save(user);
        });

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty());
    }

    @Test
    void register_withShortPasswordOrInvalidEmail_returns400AndCreatesNothing() throws Exception {
        String email = "corta-" + shortId() + "@test.com";

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Ana", "lastName": "Lopez", "email": "%s", "password": "1234567", "birthDate": "1990-05-20"}
                                """.formatted(email)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.password").exists());

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Ana", "lastName": "Lopez", "email": "sin-arroba", "password": "%s", "birthDate": "1990-05-20"}
                                """.formatted(PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.email").exists());

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        assertThat(userRepository.findByEmail(email)).isEmpty();
    }

    @Test
    void login_withBlankFields_returns400() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson("", "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.username").exists())
                .andExpect(jsonPath("$.password").exists());
    }

    // ---------- VAL-01 ----------

    @Test
    void variantUpdate_rejectsInvalidData_andStillAcceptsAValidEdit() throws Exception {
        String token = adminToken();
        ProductVariantEntity variant = createVariant(7);
        UUID productId = transaction().execute(status ->
                productVariantRepository.findById(variant.getId()).orElseThrow()
                        .getProduct().getExternalId());

        mockMvc.perform(put("/api/product-variants/{id}", variant.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(variantJson("750 ml", "-5", productId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.price").exists());

        mockMvc.perform(put("/api/product-variants/{id}", variant.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(variantJson("", "150.00", productId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.attribute").exists());

        assertThat(currentPrice(variant)).isEqualByComparingTo("100.00");

        // El mismo cuerpo que envia el frontend al editar: debe seguir funcionando.
        mockMvc.perform(put("/api/product-variants/{id}", variant.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(variantJson("750 ml", "150.00", productId)))
                .andExpect(status().isOk());

        assertThat(currentPrice(variant)).isEqualByComparingTo("150.00");
        // La edicion no modifica el stock: solo lo hacen los movimientos.
        assertThat(currentStock(variant)).isEqualTo(7);
    }

    @Test
    void stockAdjustment_rejectsInvalidData_andStillAcceptsAValidAdjustment() throws Exception {
        String token = adminToken();
        ProductVariantEntity variant = createVariant(7);

        mockMvc.perform(post("/api/product-variants/stock/adjustment")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(movementJson("-2", "   ", variant.getExternalId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").exists());

        mockMvc.perform(post("/api/product-variants/stock/adjustment")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "Rotura en deposito", "variantId": "%s"}
                                """.formatted(variant.getExternalId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.quantity").exists());

        assertThat(currentStock(variant)).isEqualTo(7);

        mockMvc.perform(post("/api/product-variants/stock/adjustment")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(movementJson("-2", "Rotura en deposito", variant.getExternalId())))
                .andExpect(status().isOk());

        assertThat(currentStock(variant)).isEqualTo(5);
    }

    @Test
    void variantCreation_stillRegistersTheInitialStockAsAnEntry() throws Exception {
        String token = adminToken();
        ProductVariantEntity existing = createVariant(0);
        UUID productId = transaction().execute(status ->
                productVariantRepository.findById(existing.getId()).orElseThrow()
                        .getProduct().getExternalId());

        String body = mockMvc.perform(post("/api/product-variants")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "attribute": "1500 ml",
                                  "price": 250.50,
                                  "stock": 12,
                                  "initialCost": 160,
                                  "wholesalePrice": 200.00,
                                  "wholesaleMinQty": 6,
                                  "productId": "%s"
                                }
                                """.formatted(productId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stock").value(12))
                .andReturn()
                .getResponse()
                .getContentAsString();

        UUID createdId = UUID.fromString(JsonPath.read(body, "$.externalId"));
        ProductVariantEntity created = transaction().execute(status ->
                productVariantRepository.findByExternalId(createdId).orElseThrow());

        assertThat(currentStock(created)).isEqualTo(12);
        assertThat(movementsOf(created)).singleElement()
                .satisfies(movement -> assertThat(movement.getResultingStock()).isEqualTo(12));
    }

    @Test
    void variantUpdate_withoutToken_isStillRejectedBySecurity() throws Exception {
        ProductVariantEntity variant = createVariant(1);

        mockMvc.perform(put("/api/product-variants/{id}", variant.getExternalId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    // ---------- helpers ----------

    private String adminToken() throws Exception {
        String email = "admin-" + shortId() + "@test.com";

        userService.create(UserRequestDTO.builder().birthDate(java.time.LocalDate.now().minusYears(30))
                .email(email)
                .name("Admin")
                .lastName("Test")
                .password(PASSWORD)
                .role(Roles.ROLE_ADMIN)
                .build());

        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return JsonPath.read(body, "$.token");
    }

    private List<Roles> rolesOf(String email) {
        return transaction().execute(status ->
                credentialsRepository.findByUsername(email).orElseThrow()
                        .getRoles().stream()
                        .map(role -> role.getRole())
                        .toList());
    }

    private BigDecimal currentPrice(ProductVariantEntity variant) {
        return transaction().execute(status ->
                productVariantRepository.findById(variant.getId()).orElseThrow().getPrice());
    }

    private static String shortId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private static String loginJson(String username, String password) {
        return """
                {"username": "%s", "password": "%s"}
                """.formatted(username, password);
    }

    private static String variantJson(String attribute, String price, UUID productId) {
        return """
                {
                  "attribute": "%s",
                  "price": %s,
                  "stock": 999,
                  "wholesalePrice": null,
                  "wholesaleMinQty": null,
                  "productId": "%s"
                }
                """.formatted(attribute, price, productId);
    }

    private static String movementJson(String quantity, String reason, UUID variantId) {
        return """
                {"quantity": %s, "reason": "%s", "variantId": "%s"}
                """.formatted(quantity, reason, variantId);
    }
}
