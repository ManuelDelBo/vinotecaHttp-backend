package com.utn.vinoteca.features.cart.controller;

import com.utn.vinoteca.exception.GlobalExceptionHandler;
import com.utn.vinoteca.features.cart.dto.CartResponseDTO;
import com.utn.vinoteca.features.cart.service.ICartService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * QTY-01. La cantidad minima de un item del carrito es 1. Un valor invalido
 * se rechaza con 400: nunca se convierte en otra cantidad.
 */
@ExtendWith(MockitoExtension.class)
class CartControllerValidationTest {

    private static final String USER = "cliente@test.com";
    private static final UUID VARIANT_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");

    @Mock
    private ICartService cartService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new CartController(cartService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void addCartItem_whenQuantityIsValid_shouldCallService() throws Exception {
        when(cartService.addCartItem(eq(USER), any())).thenReturn(new CartResponseDTO());

        mockMvc.perform(post("/api/carts/items")
                        .principal(new TestingAuthenticationToken(USER, null))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(itemJson("1")))
                .andExpect(status().isOk());

        verify(cartService).addCartItem(eq(USER), any());
    }

    @ParameterizedTest(name = "cantidad {0}")
    @ValueSource(strings = {"-3", "0", "null", "2.5", "\"abc\""})
    void addCartItem_whenQuantityIsInvalid_shouldReturn400WithoutCallingService(String quantity) throws Exception {
        mockMvc.perform(post("/api/carts/items")
                        .principal(new TestingAuthenticationToken(USER, null))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(itemJson(quantity)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(cartService);
    }

    @Test
    void addCartItem_whenVariantIsMissing_shouldReturn400() throws Exception {
        mockMvc.perform(post("/api/carts/items")
                        .principal(new TestingAuthenticationToken(USER, null))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\": 1}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(cartService);
    }

    @ParameterizedTest(name = "cantidad {0}")
    @ValueSource(strings = {"-3", "0", "null", "2.5"})
    void updateCartItemQuantity_whenQuantityIsInvalid_shouldReturn400WithoutCallingService(String quantity)
            throws Exception {

        mockMvc.perform(patch("/api/carts/items/{id}", VARIANT_ID)
                        .principal(new TestingAuthenticationToken(USER, null))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\": " + quantity + "}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(cartService);
    }

    @ParameterizedTest(name = "cantidad {0}")
    @ValueSource(strings = {"-3", "0", "null"})
    void createOrUpdateCart_whenAnItemQuantityIsInvalid_shouldReturn400WithoutCallingService(String quantity)
            throws Exception {

        mockMvc.perform(post("/api/carts")
                        .principal(new TestingAuthenticationToken(USER, null))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\": [" + itemJson(quantity) + "]}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(cartService);
    }

    private static String itemJson(String quantity) {
        return "{\"productVariantId\": \"" + VARIANT_ID + "\", \"quantity\": " + quantity + "}";
    }
}
