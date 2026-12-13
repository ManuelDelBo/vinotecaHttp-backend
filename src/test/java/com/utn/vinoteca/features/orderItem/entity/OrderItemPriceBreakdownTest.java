package com.utn.vinoteca.features.orderItem.entity;

import com.utn.vinoteca.features.pricing.engine.PriceSource;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * La aplicacion valida lo que la base no puede: promotion_id solo con origen PROMOTION (esa columna queda fuera de los
 * CHECK de la V6) y que los importes cierren con subtotal como importe autoritativo.
 */
class OrderItemPriceBreakdownTest {

    private static OrderItemEntity.OrderItemEntityBuilder base() {
        return OrderItemEntity.builder().quantity(3).unitPrice(new BigDecimal("6666.67")).subtotal(new BigDecimal("20000.00"));
    }

    private static OrderItemEntity twoForOne() {
        return base()
                .originalUnitPrice(new BigDecimal("10000.00"))
                .discountAmount(new BigDecimal("10000.00"))
                .priceSource(PriceSource.PROMOTION)
                .promotionId(7L)
                .promotionNameSnapshot("Fin de semana")
                .promotionDetailSnapshot("2x1")
                .build();
    }

    @Test
    void historicalItem_withoutBreakdown_isValid() {
        OrderItemEntity legacy = base().build();

        assertThat(legacy.hasPriceBreakdown()).isFalse();
        assertThatCode(legacy::assertPriceBreakdownIsConsistent).doesNotThrowAnyException();
    }

    @Test
    void twoForOne_isValid_evenThoughUnitPriceTimesQuantityIsOneCentOff() {
        OrderItemEntity item = twoForOne();

        // 6.666,67 x 3 = 20.000,01: el unitario efectivo NO interviene, el subtotal manda.
        assertThat(item.getUnitPrice().multiply(BigDecimal.valueOf(3))).isEqualByComparingTo("20000.01");
        assertThatCode(item::assertPriceBreakdownIsConsistent).doesNotThrowAnyException();
    }

    @Test
    void anItemBuiltFromUnitPriceTimesQuantity_isRejected() {
        OrderItemEntity item = twoForOne();
        item.setSubtotal(new BigDecimal("20000.01"));

        assertThatThrownBy(item::assertPriceBreakdownIsConsistent)
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no cierra");
    }

    @Test
    void promotionId_cannotBeSetWhenTheSourceIsNotPromotion() {
        OrderItemEntity retail = base().subtotal(new BigDecimal("30000.00")).originalUnitPrice(new BigDecimal("10000.00"))
                .discountAmount(BigDecimal.ZERO).priceSource(PriceSource.RETAIL).promotionId(7L).build();
        OrderItemEntity wholesale = base().subtotal(new BigDecimal("25500.00")).originalUnitPrice(new BigDecimal("10000.00"))
                .discountAmount(new BigDecimal("4500.00")).priceSource(PriceSource.WHOLESALE).promotionId(7L).build();
        OrderItemEntity noSource = base().promotionId(7L).build();

        for (OrderItemEntity item : new OrderItemEntity[] {retail, wholesale, noSource}) {
            assertThatThrownBy(item::assertPriceBreakdownIsConsistent)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("promotion_id solo puede informarse cuando price_source es PROMOTION");
        }
    }

    @Test
    void promotionId_mayBeNullEvenWithPromotionSource_becauseTheFkSetsItToNullWhenThePromotionIsDeleted() {
        OrderItemEntity item = twoForOne();
        item.setPromotionId(null);

        assertThatCode(item::assertPriceBreakdownIsConsistent).doesNotThrowAnyException();
        assertThat(item.getPromotionNameSnapshot()).isEqualTo("Fin de semana");
    }

    @Test
    void retailAndWholesale_areValidWithoutPromotionData() {
        OrderItemEntity wholesale = base().quantity(5).subtotal(new BigDecimal("42500.00"))
                .unitPrice(new BigDecimal("8500.00")).originalUnitPrice(new BigDecimal("10000.00"))
                .discountAmount(new BigDecimal("7500.00")).priceSource(PriceSource.WHOLESALE).build();

        assertThatCode(wholesale::assertPriceBreakdownIsConsistent).doesNotThrowAnyException();
    }

    @Test
    void incompleteOrInconsistentBreakdowns_areRejected() {
        OrderItemEntity onlyOriginalPrice = base().originalUnitPrice(new BigDecimal("10000.00")).build();
        OrderItemEntity missingSource = base().originalUnitPrice(new BigDecimal("10000.00"))
                .discountAmount(new BigDecimal("10000.00")).build();
        OrderItemEntity discountWithoutOriginal = base().discountAmount(BigDecimal.ONE).build();
        OrderItemEntity promotionWithoutName = twoForOne();
        promotionWithoutName.setPromotionNameSnapshot(null);
        OrderItemEntity promotionWithoutDetail = twoForOne();
        promotionWithoutDetail.setPromotionDetailSnapshot(null);
        OrderItemEntity wholesaleWithPromotionName = twoForOne();
        wholesaleWithPromotionName.setPriceSource(PriceSource.WHOLESALE);
        wholesaleWithPromotionName.setPromotionId(null);
        OrderItemEntity negativeDiscount = twoForOne();
        negativeDiscount.setDiscountAmount(new BigDecimal("-1.00"));

        for (OrderItemEntity item : new OrderItemEntity[] {onlyOriginalPrice, missingSource, discountWithoutOriginal,
                promotionWithoutName, promotionWithoutDetail, wholesaleWithPromotionName, negativeDiscount}) {
            assertThatThrownBy(item::assertPriceBreakdownIsConsistent).isInstanceOf(IllegalStateException.class);
        }
    }
}
