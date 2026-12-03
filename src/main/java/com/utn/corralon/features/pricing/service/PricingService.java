package com.utn.corralon.features.pricing.service;

import com.utn.corralon.config.AppTime;
import com.utn.corralon.features.pricing.engine.PriceLine;
import com.utn.corralon.features.pricing.engine.PriceQuote;
import com.utn.corralon.features.pricing.engine.PricingEngine;
import com.utn.corralon.features.pricing.engine.PromotionRule;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Fachada unica de precios de venta. Catalogo, carrito (cuenta e invitado) y checkout piden aca el precio; nadie mas
 * lo calcula.
 *
 * Reparto de responsabilidades:
 * <ul>
 *   <li>{@link PromotionSource}: que promociones estan vigentes (una consulta por lote, hora de Argentina).</li>
 *   <li>{@link PricingEngine}: cual es el menor importe final para el cliente (funcion pura).</li>
 *   <li>Esta clase: arma la solicitud, toma "ahora" UNA vez por operacion y devuelve el resultado.</li>
 * </ul>
 *
 * Regla vigente (ver {@link PricingEngine}): gana el menor importe entre minorista, mayorista y las promociones
 * vigentes; sin acumulacion y sin prioridades.
 */
@Service
public class PricingService {

    /** Una linea a cotizar: una variante y la cantidad de esa variante. */
    public record QuoteRequest(ProductVariantEntity variant, int quantity) {
    }

    private final PromotionSource promotionSource;
    private final Clock clock;

    public PricingService(PromotionSource promotionSource, @Qualifier(AppTime.ARGENTINA_CLOCK) Clock clock) {
        this.promotionSource = promotionSource;
        this.clock = clock;
    }

    /** Cotiza una linea. */
    public PriceQuote quote(ProductVariantEntity variant, int quantity) {
        return quoteAll(List.of(new QuoteRequest(variant, quantity))).get(0);
    }

    /**
     * Cotiza varias lineas con UNA sola lectura de promociones y UN solo "ahora". El resultado respeta el orden de la
     * solicitud.
     */
    public List<PriceQuote> quoteAll(List<QuoteRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            return List.of();
        }

        LocalDateTime now = LocalDateTime.now(clock);

        List<ProductVariantEntity> variants = requests.stream().map(QuoteRequest::variant).distinct().toList();
        Map<UUID, List<PromotionRule>> promotions = promotionSource.promotionsFor(variants, now);

        return requests.stream()
                .map(request -> PricingEngine.quote(
                        lineOf(request.variant()),
                        request.quantity(),
                        promotions.getOrDefault(request.variant().getExternalId(), List.of())))
                .toList();
    }

    /**
     * Precio unitario de una linea (compatibilidad con el carrito y el pedido actuales). Con promociones X por Y es el
     * unitario EFECTIVO (total final / cantidad): para importes de la linea usar {@link #quote}.
     */
    public BigDecimal calculateUnitPrice(ProductVariantEntity variant, Integer quantity) {
        if (quantity == null) {
            return variant.getPrice();
        }

        return quote(variant, quantity).effectiveUnitPrice();
    }

    private static PriceLine lineOf(ProductVariantEntity variant) {
        return new PriceLine(variant.getPrice(), variant.getWholesalePrice(), variant.getWholesaleMinQty());
    }
}
