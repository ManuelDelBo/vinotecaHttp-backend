package com.utn.corralon.features.cart.service;

import com.utn.corralon.features.cart.dto.CartResponseDTO;
import com.utn.corralon.features.cart_item.dto.CartItemResponseDTO;
import com.utn.corralon.features.pricing.engine.PriceQuote;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Traduce lo que calcula el motor de precios a las respuestas del carrito. Lo usan el carrito de la cuenta y la vista
 * previa del carrito de invitado, para que el desglose sea identico en los dos (y coincida con el del checkout).
 */
public final class CartPricing {

    private CartPricing() {
    }

    /** Copia el desglose de una cotizacion a la linea del carrito. */
    public static void applyQuote(CartItemResponseDTO item, PriceQuote quote) {
        item.setUnitPrice(quote.effectiveUnitPrice());
        item.setOriginalUnitPrice(quote.originalUnitPrice());
        item.setOriginalTotal(quote.originalTotal());
        item.setDiscountAmount(quote.discountAmount());
        item.setLineTotal(quote.finalTotal());
        item.setPriceSource(quote.source());

        if (quote.promotion() != null) {
            item.setPromotionName(quote.promotion().name());
            item.setPromotionDetail(quote.promotion().detail());
        }
    }

    /**
     * Totales del carrito. Solo cuentan las lineas que hoy se pueden comprar: {@code totalAmount} (lo que se paga),
     * {@code itemsOriginalTotal} (a precio de lista) y {@code promotionsDiscountTotal} (la diferencia).
     */
    public static void applyTotals(CartResponseDTO cart, List<CartItemResponseDTO> items) {
        List<CartItemResponseDTO> available = items.stream()
                .filter(item -> Boolean.TRUE.equals(item.getAvailable()))
                .toList();

        cart.setTotalAmount(sum(available, CartItemResponseDTO::getLineTotal));
        cart.setItemsOriginalTotal(sum(available, CartItemResponseDTO::getOriginalTotal));
        cart.setPromotionsDiscountTotal(sum(available, CartItemResponseDTO::getDiscountAmount));
    }

    /** Total final de una lista de cotizaciones (lo que se compara con expectedTotal y se guarda en el pedido). */
    public static BigDecimal finalTotal(List<PriceQuote> quotes) {
        return quotes.stream().filter(Objects::nonNull).map(PriceQuote::finalTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private static BigDecimal sum(List<CartItemResponseDTO> items,
                                  java.util.function.Function<CartItemResponseDTO, BigDecimal> value) {
        return items.stream().map(value).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, java.math.RoundingMode.HALF_UP);
    }
}
