package com.utn.vinoteca.features.cart.service;

import com.utn.vinoteca.features.cart_item.dto.CartItemAvailability;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;

/**
 * Regla unica de "se puede comprar", compartida por el carrito de la cuenta, la vista
 * previa del carrito de invitado y la transferencia del carrito de invitado.
 */
public final class CartAvailabilityRules {

    private CartAvailabilityRules() {
    }

    public static CartItemAvailability availabilityOf(ProductVariantEntity variant, int quantity) {
        if (!Boolean.TRUE.equals(variant.getActive())) {
            return CartItemAvailability.VARIANT_INACTIVE;
        }

        if (variant.getProduct() == null || !variant.getProduct().isActive()) {
            return CartItemAvailability.PRODUCT_INACTIVE;
        }

        int stock = variant.getStock() != null ? variant.getStock() : 0;

        if (stock <= 0) {
            return CartItemAvailability.OUT_OF_STOCK;
        }

        if (stock < quantity) {
            return CartItemAvailability.INSUFFICIENT_STOCK;
        }

        return CartItemAvailability.AVAILABLE;
    }

    /** Stock que se puede comprar hoy (0 si la variante o el producto estan inactivos). */
    public static int purchasableStock(ProductVariantEntity variant) {
        boolean sellable = Boolean.TRUE.equals(variant.getActive())
                && variant.getProduct() != null
                && variant.getProduct().isActive();

        if (!sellable || variant.getStock() == null) {
            return 0;
        }

        return Math.max(variant.getStock(), 0);
    }

    public static String describe(ProductVariantEntity variant) {
        String productName = variant.getProduct() != null ? variant.getProduct().getName() : null;

        if (productName == null || productName.isBlank()) {
            return variant.getAttribute();
        }

        return productName + " - " + variant.getAttribute();
    }
}
