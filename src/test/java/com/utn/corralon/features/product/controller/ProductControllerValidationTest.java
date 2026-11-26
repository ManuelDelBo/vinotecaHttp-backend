package com.utn.corralon.features.product.controller;

import com.utn.corralon.exception.GlobalExceptionHandler;
import com.utn.corralon.features.product.dto.ProductResponseDTO;
import com.utn.corralon.features.product.service.IProductService;
import com.utn.corralon.features.product.service.ProductCreationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.UUID;
import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * VAL-01. La edicion de productos debe aplicar las mismas validaciones que el alta.
 */
@ExtendWith(MockitoExtension.class)
class ProductControllerValidationTest {

    private static final UUID PRODUCT_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final String RELATED_ID = "\"44444444-4444-4444-4444-444444444444\"";
    private static final String LONG_TEXT = "\"" + "a".repeat(256) + "\"";

    @Mock
    private IProductService productService;

    @Mock
    private ProductCreationService productCreationService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new ProductController(productService, productCreationService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void update_whenBodyIsValid_shouldCallService() throws Exception {
        when(productService.update(eq(PRODUCT_ID), any())).thenReturn(new ProductResponseDTO());

        mockMvc.perform(put("/api/products/{id}", PRODUCT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("\"Malbec Reserva\"", "null", RELATED_ID, RELATED_ID, RELATED_ID)))
                .andExpect(status().is2xxSuccessful());

        verify(productService).update(eq(PRODUCT_ID), any());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidProducts")
    void update_whenBodyIsInvalid_shouldReturn400WithoutCallingService(
            String description, String body, String invalidField) throws Exception {

        mockMvc.perform(put("/api/products/{id}", PRODUCT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$." + invalidField).exists());

        verifyNoInteractions(productService);
    }

    static Stream<Arguments> invalidProducts() {
        return Stream.of(
                Arguments.of("nombre vacio",
                        productJson("\"   \"", "null", RELATED_ID, RELATED_ID, RELATED_ID), "name"),
                Arguments.of("nombre nulo",
                        productJson("null", "null", RELATED_ID, RELATED_ID, RELATED_ID), "name"),
                Arguments.of("nombre de 256 caracteres",
                        productJson(LONG_TEXT, "null", RELATED_ID, RELATED_ID, RELATED_ID), "name"),
                Arguments.of("descripcion de 256 caracteres",
                        productJson("\"Malbec\"", LONG_TEXT, RELATED_ID, RELATED_ID, RELATED_ID), "description"),
                Arguments.of("proveedor nulo",
                        productJson("\"Malbec\"", "null", "null", RELATED_ID, RELATED_ID), "supplierId"),
                Arguments.of("categoria nula",
                        productJson("\"Malbec\"", "null", RELATED_ID, "null", RELATED_ID), "categoryId"),
                Arguments.of("marca nula",
                        productJson("\"Malbec\"", "null", RELATED_ID, RELATED_ID, "null"), "brandId")
        );
    }

    private static String productJson(String name, String description,
                                      String supplierId, String categoryId, String brandId) {
        return """
                {
                  "name": %s,
                  "description": %s,
                  "supplierId": %s,
                  "categoryId": %s,
                  "brandId": %s
                }
                """.formatted(name, description, supplierId, categoryId, brandId);
    }
}
