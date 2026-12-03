package com.utn.corralon.features.cart.service;

import com.utn.corralon.features.cart.dto.CartRequestDTO;
import com.utn.corralon.features.cart.dto.CartResponseDTO;
import com.utn.corralon.features.cart.dto.CheckoutResultDTO;
import com.utn.corralon.features.cart.entity.CartEntity;
import com.utn.corralon.features.cart_item.dto.CartItemQuantityUpdateDTO;
import com.utn.corralon.features.cart_item.dto.CartItemRequestDTO;
import com.utn.corralon.features.order.dto.OrderResponseDTO;
import com.utn.corralon.features.order.enums.DeliveryType;

import java.util.UUID;

public interface ICartService {

    CartResponseDTO createOrUpdateCart(String username, CartRequestDTO cartRequest);

    /**
     * Agrega una variante al carrito (o suma unidades si ya estaba). Valida
     * solo esa variante: el resto de los items no influye en el resultado.
     */
    CartResponseDTO addCartItem(String username, CartItemRequestDTO request);

    CartResponseDTO updateCartItemQuantity(
            String username,
            UUID productVariantId,
            CartItemQuantityUpdateDTO updateDTO
    );

    CartResponseDTO removeCartItem(String username, UUID productVariantId);

    CartResponseDTO getCart(String username);

    void clearCart(String username);

    OrderResponseDTO checkout(
            String username,
            UUID addressId,
            DeliveryType deliveryType
    );

    CheckoutResultDTO checkout(
            String username,
            UUID addressId,
            DeliveryType deliveryType,
            String idempotencyKey
    );

    /**
     * Checkout con el total que el cliente estaba viendo. Si {@code expectedTotal} no es nulo y no coincide con el
     * total vigente, no se crea el pedido y se lanza CheckoutPriceChangedException. Nulo = sin comparacion.
     */
    CheckoutResultDTO checkout(
            String username,
            UUID addressId,
            DeliveryType deliveryType,
            String idempotencyKey,
            java.math.BigDecimal expectedTotal
    );

    CartEntity getCartEntity(String username);
}
