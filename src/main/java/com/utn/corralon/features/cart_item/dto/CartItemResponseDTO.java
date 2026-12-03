package com.utn.corralon.features.cart_item.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.utn.corralon.features.pricing.engine.PriceSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CartItemResponseDTO {
    private UUID externalId;
    private UUID cartExternalId;
    private UUID productVariantExternalId;

    private String productName; // <-- Nuevo
    private String variantAttribute; // <-- Nuevo
    // Precio unitario EFECTIVO (importe final de la linea / cantidad). Solo referencial: para mostrar importes usar
    // lineTotal, originalTotal y discountAmount (con 2x1 el unitario por la cantidad puede diferir un centavo).
    private BigDecimal unitPrice; // <-- Nuevo

    // Desglose de la linea (mismo calculo que usa el checkout): lista x cantidad - descuento = lineTotal.
    private BigDecimal originalUnitPrice;
    private BigDecimal originalTotal;
    private BigDecimal discountAmount;
    private BigDecimal lineTotal;
    private PriceSource priceSource;
    private String promotionName;
    private String promotionDetail;

    private Integer quantity;
    private LocalDateTime createdAt;

    // Disponibilidad actual del item. Un item no disponible no se cuenta en
    // el total del carrito y debe quitarse o ajustarse antes del checkout.
    private Boolean available;
    private CartItemAvailability availability;

    // Stock que se puede comprar hoy (0 si la variante o el producto estan inactivos).
    private Integer availableStock;
}
