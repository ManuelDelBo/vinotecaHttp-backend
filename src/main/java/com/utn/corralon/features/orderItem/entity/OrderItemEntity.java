package com.utn.corralon.features.orderItem.entity;

import com.utn.corralon.features.cost.CostSource;
import com.utn.corralon.features.order.entity.OrderEntity;
import com.utn.corralon.features.pricing.engine.PriceSource;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name="orderItems")
public class OrderItemEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name="externalId",nullable = false,unique = true,updatable = false)
    @UuidGenerator
    private UUID externalId= UUID.randomUUID();

    @ManyToOne(fetch= FetchType.LAZY)
    @JoinColumn(name="order_id",nullable = false)
    private OrderEntity order;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name="product_variant_id",nullable = false)
    private ProductVariantEntity productVariant;

    // Snapshots al momento de crear el pedido (NULL en pedidos historicos).
    @Column(name = "productNameSnapshot", length = 255)
    private String productNameSnapshot;

    @Column(name = "variantAttributeSnapshot", length = 255)
    private String variantAttributeSnapshot;

    @Column(name="quantity",nullable = false)
    private Integer quantity;

    @Column(name="unit_price",nullable = false,precision = 19, scale = 2)
    private BigDecimal unitPrice;

    // Importe FINAL y autoritativo de la linea. No se recalcula nunca a partir de unit_price.
    @Column(name="subtotal",nullable = false,precision = 19, scale = 2)
    private BigDecimal subtotal; // SE LO SUMAMOS AUNQUE NO ESTE EN EL DER PORQUE ES IMPORTANTE YA QUE HAY QUE TENER UN HISTORIAL DE PRECIOS

    // ------------------------------------------------------------------ desglose del precio (V6)
    // Pedidos anteriores a la migracion: todo NULL. Pedidos nuevos: desglose completo y congelado.
    // unit_price (arriba) es, en pedidos nuevos, el precio unitario EFECTIVO (subtotal / cantidad): referencial.

    /** Precio minorista de lista al confirmar el pedido. */
    @Column(name = "original_unit_price", precision = 19, scale = 2)
    private BigDecimal originalUnitPrice;

    /** Descuento total de la linea: lista x cantidad - subtotal. */
    @Column(name = "discount_amount", precision = 19, scale = 2)
    private BigDecimal discountAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "price_source", length = 16)
    private PriceSource priceSource;

    /** Promocion aplicada. Solo puede informarse si el origen es PROMOTION (la base no lo puede exigir: ver V6). */
    @Column(name = "promotion_id")
    private Long promotionId;

    @Column(name = "promotion_name_snapshot", length = 255)
    private String promotionNameSnapshot;

    @Column(name = "promotion_detail_snapshot", length = 100)
    private String promotionDetailSnapshot;

    // ------------------------------------------------------------------ costo historico (V11): solo administrativo
    // Costo promedio con el que salieron las unidades al crear el pedido. NULL: pedido anterior o costo desconocido.

    @Column(name = "unit_cost", precision = 19, scale = 4)
    private BigDecimal unitCost;

    @Enumerated(EnumType.STRING)
    @Column(name = "unit_cost_source", length = 32)
    private CostSource unitCostSource;

    public boolean hasPriceBreakdown() {
        return originalUnitPrice != null;
    }

    /**
     * Coherencia del desglose. La base garantiza los importes con un CHECK, pero NO puede exigir que promotion_id solo
     * se informe cuando el origen es PROMOTION (esa columna tiene clave foranea con ON DELETE SET NULL y MySQL no la
     * admite en un CHECK): esa regla se valida aca, antes de guardar.
     */
    @PrePersist
    @PreUpdate
    public void assertPriceBreakdownIsConsistent() {
        if (promotionId != null && priceSource != PriceSource.PROMOTION) {
            throw new IllegalStateException(
                    "promotion_id solo puede informarse cuando price_source es PROMOTION.");
        }

        if (originalUnitPrice == null) {
            if (discountAmount != null || priceSource != null || promotionId != null
                    || promotionNameSnapshot != null || promotionDetailSnapshot != null) {
                throw new IllegalStateException("El desglose del precio esta incompleto: falta original_unit_price.");
            }
            return;
        }

        if (discountAmount == null || priceSource == null || quantity == null || subtotal == null) {
            throw new IllegalStateException("El desglose del precio esta incompleto.");
        }

        if (discountAmount.signum() < 0 || subtotal.signum() < 0 || originalUnitPrice.signum() < 0) {
            throw new IllegalStateException("El desglose del precio no admite importes negativos.");
        }

        // subtotal es el importe autoritativo: el unitario efectivo (unit_price) no interviene.
        if (originalUnitPrice.multiply(BigDecimal.valueOf(quantity)).subtract(discountAmount).compareTo(subtotal) != 0) {
            throw new IllegalStateException(
                    "El desglose no cierra: precio de lista x cantidad - descuento debe ser igual al subtotal.");
        }

        boolean promotion = priceSource == PriceSource.PROMOTION;
        boolean hasPromotionText = promotionNameSnapshot != null && promotionDetailSnapshot != null;

        if (promotion && !hasPromotionText) {
            throw new IllegalStateException("Una linea con origen PROMOTION necesita el nombre y el detalle de la promocion.");
        }

        if (!promotion && (promotionNameSnapshot != null || promotionDetailSnapshot != null)) {
            throw new IllegalStateException("Solo el origen PROMOTION admite nombre y detalle de promocion.");
        }
    }
}
