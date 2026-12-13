package com.utn.vinoteca.features.productVariant.controller;

import com.utn.vinoteca.exception.GlobalExceptionHandler;
import com.utn.vinoteca.features.productVariant.dto.ProductVariantResponseDTO;
import com.utn.vinoteca.features.productVariant.service.IProductVariantService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.UUID;
import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * VAL-01. La edicion de variantes y los movimientos de stock deben rechazar
 * datos invalidos con 400 antes de llegar al servicio.
 */
@ExtendWith(MockitoExtension.class)
class ProductVariantControllerValidationTest {

    private static final UUID VARIANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String PRODUCT_ID = "22222222-2222-2222-2222-222222222222";
    private static final String LONG_TEXT = "a".repeat(256);

    @Mock
    private IProductVariantService productVariantService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new ProductVariantController(productVariantService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    // ---------- PUT /api/product-variants/{id} ----------

    @Test
    void update_whenBodyIsValid_shouldCallServiceAndReturn200() throws Exception {
        when(productVariantService.update(eq(VARIANT_ID), any()))
                .thenReturn(new ProductVariantResponseDTO());

        mockMvc.perform(put("/api/product-variants/{id}", VARIANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(variantJson("\"750 ml\"", "1500.50", "10", "1200.00", "6", quoted(PRODUCT_ID))))
                .andExpect(status().isOk());

        verify(productVariantService).update(eq(VARIANT_ID), any());
    }

    @Test
    void update_whenWholesaleFieldsAreOmitted_shouldReturn200() throws Exception {
        when(productVariantService.update(eq(VARIANT_ID), any()))
                .thenReturn(new ProductVariantResponseDTO());

        mockMvc.perform(put("/api/product-variants/{id}", VARIANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(variantJson("\"750 ml\"", "1500", "0", "null", "null", quoted(PRODUCT_ID))))
                .andExpect(status().isOk());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidVariants")
    void update_whenBodyIsInvalid_shouldReturn400WithoutCallingService(
            String description, String body, String invalidField) throws Exception {

        mockMvc.perform(put("/api/product-variants/{id}", VARIANT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$." + invalidField).exists());

        verifyNoInteractions(productVariantService);
    }

    static Stream<Arguments> invalidVariants() {
        String product = quoted(PRODUCT_ID);
        return Stream.of(
                Arguments.of("precio negativo",
                        variantJson("\"750 ml\"", "-5", "10", "null", "null", product), "price"),
                Arguments.of("precio cero",
                        variantJson("\"750 ml\"", "0", "10", "null", "null", product), "price"),
                Arguments.of("precio nulo",
                        variantJson("\"750 ml\"", "null", "10", "null", "null", product), "price"),
                Arguments.of("precio con tres decimales",
                        variantJson("\"750 ml\"", "10.999", "10", "null", "null", product), "price"),
                Arguments.of("precio fuera de rango",
                        variantJson("\"750 ml\"", "100000000", "10", "null", "null", product), "price"),
                Arguments.of("atributo vacio",
                        variantJson("\"   \"", "100", "10", "null", "null", product), "attribute"),
                Arguments.of("atributo nulo",
                        variantJson("null", "100", "10", "null", "null", product), "attribute"),
                Arguments.of("atributo de 256 caracteres",
                        variantJson(quoted(LONG_TEXT), "100", "10", "null", "null", product), "attribute"),
                Arguments.of("stock negativo",
                        variantJson("\"750 ml\"", "100", "-1", "null", "null", product), "stock"),
                Arguments.of("stock nulo",
                        variantJson("\"750 ml\"", "100", "null", "null", "null", product), "stock"),
                Arguments.of("stock fuera de rango",
                        variantJson("\"750 ml\"", "100", "1000001", "null", "null", product), "stock"),
                Arguments.of("precio mayorista negativo",
                        variantJson("\"750 ml\"", "100", "10", "-1", "6", product), "wholesalePrice"),
                Arguments.of("cantidad minima mayorista cero",
                        variantJson("\"750 ml\"", "100", "10", "80", "0", product), "wholesaleMinQty"),
                Arguments.of("producto nulo",
                        variantJson("\"750 ml\"", "100", "10", "null", "null", "null"), "productId")
        );
    }

    // ---------- POST /api/product-variants/stock/adjustment y /stock/entry ----------

    @Test
    void adjustStock_whenBodyIsValid_shouldCallServiceAndReturn200() throws Exception {
        when(productVariantService.adjustStock(any(), eq("admin@test.com")))
                .thenReturn(new ProductVariantResponseDTO());

        mockMvc.perform(post("/api/product-variants/stock/adjustment")
                        .principal(new TestingAuthenticationToken("admin@test.com", null))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(movementJson("-3", "\"Rotura en deposito\"", quoted(VARIANT_ID.toString()))))
                .andExpect(status().isOk());

        verify(productVariantService).adjustStock(any(), eq("admin@test.com"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidMovements")
    void adjustStock_whenBodyIsInvalid_shouldReturn400WithoutCallingService(
            String description, String body, String invalidField) throws Exception {

        mockMvc.perform(post("/api/product-variants/stock/adjustment")
                        .principal(new TestingAuthenticationToken("admin@test.com", null))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$." + invalidField).exists());

        verifyNoInteractions(productVariantService);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidReceipts")
    void registerEntry_whenBodyIsInvalid_shouldReturn400WithoutCallingService(
            String description, String body, String invalidField) throws Exception {

        mockMvc.perform(post("/api/product-variants/stock/entry")
                        .principal(new TestingAuthenticationToken("admin@test.com", null))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$." + invalidField).exists());

        verifyNoInteractions(productVariantService);
    }

    static Stream<Arguments> invalidReceipts() {
        String variant = quoted(VARIANT_ID.toString());
        String date = "\"2026-12-01\"";
        return Stream.of(
                Arguments.of("sin costo", receiptJson(variant, "5", "null", date), "unitCost"),
                Arguments.of("costo cero", receiptJson(variant, "5", "0", date), "unitCost"),
                Arguments.of("costo negativo", receiptJson(variant, "5", "-10", date), "unitCost"),
                Arguments.of("costo con tres decimales", receiptJson(variant, "5", "1.005", date), "unitCost"),
                Arguments.of("cantidad cero", receiptJson(variant, "0", "10", date), "quantity"),
                Arguments.of("cantidad nula", receiptJson(variant, "null", "10", date), "quantity"),
                Arguments.of("sin fecha", receiptJson(variant, "5", "10", "null"), "receivedOn"),
                Arguments.of("variante nula", receiptJson("null", "5", "10", date), "variantId")
        );
    }

    private static String receiptJson(String variantId, String quantity, String unitCost, String receivedOn) {
        return """
                {"variantId": %s, "quantity": %s, "unitCost": %s, "receivedOn": %s}
                """.formatted(variantId, quantity, unitCost, receivedOn);
    }

    static Stream<Arguments> invalidMovements() {
        String variant = quoted(VARIANT_ID.toString());
        return Stream.of(
                Arguments.of("cantidad nula",
                        movementJson("null", "\"Rotura en deposito\"", variant), "quantity"),
                Arguments.of("cantidad fuera de rango",
                        movementJson("1000001", "\"Rotura en deposito\"", variant), "quantity"),
                Arguments.of("motivo vacio",
                        movementJson("5", "\"          \"", variant), "reason"),
                Arguments.of("motivo nulo",
                        movementJson("5", "null", variant), "reason"),
                Arguments.of("motivo de 9 caracteres",
                        movementJson("5", "\"123456789\"", variant), "reason"),
                Arguments.of("motivo de 501 caracteres",
                        movementJson("5", quoted("a".repeat(501)), variant), "reason"),
                Arguments.of("variante nula",
                        movementJson("5", "\"Rotura en deposito\"", "null"), "variantId")
        );
    }

    private static String variantJson(String attribute, String price, String stock,
                                      String wholesalePrice, String wholesaleMinQty, String productId) {
        return """
                {
                  "attribute": %s,
                  "price": %s,
                  "stock": %s,
                  "wholesalePrice": %s,
                  "wholesaleMinQty": %s,
                  "productId": %s
                }
                """.formatted(attribute, price, stock, wholesalePrice, wholesaleMinQty, productId);
    }

    private static String movementJson(String quantity, String reason, String variantId) {
        return """
                {
                  "quantity": %s,
                  "reason": %s,
                  "variantId": %s
                }
                """.formatted(quantity, reason, variantId);
    }

    private static String quoted(String value) {
        return "\"" + value + "\"";
    }
}
