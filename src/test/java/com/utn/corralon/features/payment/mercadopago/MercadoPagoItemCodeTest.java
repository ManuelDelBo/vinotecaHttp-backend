package com.utn.corralon.features.payment.mercadopago;

import com.utn.corralon.features.orderItem.entity.OrderItemEntity;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MercadoPagoItemCodeTest {

    private static List<UUID> ids() {
        List<UUID> ids = new ArrayList<>(List.of(new UUID(0, 0), new UUID(0, 1), new UUID(1, 0),
                new UUID(-1, -1), new UUID(Long.MIN_VALUE, 0), new UUID(0, Long.MIN_VALUE), new UUID(0, -1)));
        Random random = new Random(42);
        for (int i = 0; i < 10_000; i++) {
            ids.add(new UUID(random.nextLong(), random.nextLong()));
        }
        return ids;
    }

    @Test
    void everyCodeHasTheDocumentedLengthAndOnlyLettersAndDigits() {
        assertThat(ids()).allSatisfy(id -> assertThat(MercadoPagoItemCode.of(id))
                .matches("[0-9a-z]{25}")
                .hasSizeLessThanOrEqualTo(30));
    }

    @Test
    void itIsDeterministicAndReversible() {
        assertThat(ids()).allSatisfy(id -> {
            String code = MercadoPagoItemCode.of(id);

            assertThat(MercadoPagoItemCode.of(UUID.fromString(id.toString()))).isEqualTo(code);
            assertThat(MercadoPagoItemCode.variantId(code)).isEqualTo(id);
        });
    }

    @Test
    void differentVariantsGetDifferentCodes() {
        List<UUID> ids = ids();

        assertThat(new HashSet<>(ids.stream().map(MercadoPagoItemCode::of).toList())).hasSize(new HashSet<>(ids).size());
    }

    @Test
    void theOrderLineKeepsItsTitleAndAmount() {
        UUID variantId = UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e");
        ProductVariantEntity variant = mock(ProductVariantEntity.class);
        when(variant.getExternalId()).thenReturn(variantId);
        OrderItemEntity line = mock(OrderItemEntity.class);
        when(line.getProductVariant()).thenReturn(variant);
        when(line.getProductNameSnapshot()).thenReturn("Vino Malbec");
        when(line.getVariantAttributeSnapshot()).thenReturn("750 ml");
        when(line.getQuantity()).thenReturn(2);
        when(line.getSubtotal()).thenReturn(new BigDecimal("3000.00"));

        MercadoPagoOrderRequest.Item item = MercadoPagoCheckoutService.item(line);

        assertThat(item.code()).isEqualTo(MercadoPagoItemCode.of(variantId));
        assertThat(item.title()).isEqualTo("Vino Malbec 750 ml x 2");
        assertThat(item.amount()).isEqualByComparingTo("3000.00");
    }
}
