package com.utn.vinoteca.features.order.entity;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** El desglose del pedido va completo o ausente y cierra con el total (lo mismo que exige el CHECK de la V6). */
class OrderDiscountBreakdownTest {

    private static OrderEntity order(String total, String original, String discount) {
        return OrderEntity.builder()
                .total(new BigDecimal(total))
                .itemsOriginalTotal(original == null ? null : new BigDecimal(original))
                .promotionsDiscountTotal(discount == null ? null : new BigDecimal(discount))
                .build();
    }

    @Test
    void historicalOrder_withoutBreakdown_isValid() {
        OrderEntity legacy = order("4350.50", null, null);

        org.assertj.core.api.Assertions.assertThat(legacy.hasPriceBreakdown()).isFalse();
        assertThatCode(legacy::assertDiscountBreakdownIsConsistent).doesNotThrowAnyException();
    }

    @Test
    void coherentBreakdown_isValid() {
        assertThatCode(order("20000.00", "30000.00", "10000.00")::assertDiscountBreakdownIsConsistent)
                .doesNotThrowAnyException();
        assertThatCode(order("100.00", "100.00", "0.00")::assertDiscountBreakdownIsConsistent).doesNotThrowAnyException();
    }

    @Test
    void incoherentOrPartialBreakdown_isRejected() {
        assertThatThrownBy(order("20000.00", "30000.00", "9999.99")::assertDiscountBreakdownIsConsistent)
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(order("20000.00", "30000.00", null)::assertDiscountBreakdownIsConsistent)
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(order("20000.00", null, "10000.00")::assertDiscountBreakdownIsConsistent)
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(order("30500.00", "30000.00", "-500.00")::assertDiscountBreakdownIsConsistent)
                .isInstanceOf(IllegalStateException.class);
    }
}
