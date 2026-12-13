package com.utn.vinoteca.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.enums.DeliveryType;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.orderItem.entity.OrderItemEntity;
import com.utn.vinoteca.features.pricing.engine.PriceSource;
import com.utn.vinoteca.features.pricing.engine.PromotionRule;
import com.utn.vinoteca.features.pricing.service.PromotionSource;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.features.user.entity.UserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Etapa 2: desglose del precio en pedidos, carrito y vista previa, y expectedTotal en el checkout, contra MySQL real.
 *
 * Las promociones salen de un origen de prueba (todavia no existen en la base: llegan en la etapa 3). Los CHECK de la V6
 * no se ven aca (el esquema lo crea Hibernate): se ejercitan en scripts/verify-schema.ps1.
 */
class PriceBreakdownIntegrationTest extends AbstractHttpIntegrationTest {

    @MockitoBean
    private PromotionSource promotionSource;

    @Autowired
    private OrderRepository orderRepository;

    /** Promociones vigentes por variante (lo que devolveria PromotionSource). */
    private final Map<UUID, List<PromotionRule>> rules = new HashMap<>();

    @BeforeEach
    void stubPromotions() {
        rules.clear();
        when(promotionSource.promotionsFor(any(), any())).thenAnswer(invocation -> new HashMap<>(rules));
    }

    private ProductVariantEntity wine(String price, int stock) {
        return addVariant(createVariant(stock), "750 ml", price, stock, true);
    }

    private void setWholesale(ProductVariantEntity variant, String price, int minQty) {
        transaction().executeWithoutResult(status -> {
            ProductVariantEntity managed = productVariantRepository.findById(variant.getId()).orElseThrow();
            managed.setWholesalePrice(new BigDecimal(price));
            managed.setWholesaleMinQty(minQty);
            productVariantRepository.save(managed);
        });
    }

    private ResultActions addItem(String token, ProductVariantEntity variant, int quantity) throws Exception {
        return mockMvc.perform(post("/api/carts/items")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productVariantId\":\"" + variant.getExternalId() + "\",\"quantity\":" + quantity + "}"));
    }

    private ResultActions checkout(String token, String key, String expectedTotal) throws Exception {
        var request = post("/api/carts/checkout")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .header("Idempotency-Key", key)
                .param("deliveryType", "PICKUP");

        if (expectedTotal != null) {
            request = request.param("expectedTotal", expectedTotal);
        }

        return mockMvc.perform(request);
    }

    private ResultActions getCart(String token) throws Exception {
        return mockMvc.perform(get("/api/carts").header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private ResultActions getOrder(String token, String orderId) throws Exception {
        return mockMvc.perform(get("/api/orders/{id}", orderId).header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    // ------------------------------------------------------------------ 2x1: el caso de la etapa

    @Test
    void twoForOne_threeUnitsAt10000_isShownAndSavedAs30000List_10000Discount_20000Final() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity vino = wine("10000.00", 10);
        rules.put(vino.getExternalId(), List.of(PromotionRule.buyXPayY(7L, "Fin de semana", 2, 1)));

        addItem(token, vino, 3).andExpect(status().isOk());

        // El carrito muestra el mismo desglose que se va a guardar.
        getCart(token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cartItems[0].originalUnitPrice").value(10000.00))
                .andExpect(jsonPath("$.cartItems[0].originalTotal").value(30000.00))
                .andExpect(jsonPath("$.cartItems[0].discountAmount").value(10000.00))
                .andExpect(jsonPath("$.cartItems[0].lineTotal").value(20000.00))
                .andExpect(jsonPath("$.cartItems[0].priceSource").value("PROMOTION"))
                .andExpect(jsonPath("$.cartItems[0].promotionName").value("Fin de semana"))
                .andExpect(jsonPath("$.cartItems[0].promotionDetail").value("2x1"))
                .andExpect(jsonPath("$.cartItems[0].unitPrice").value(6666.67))
                .andExpect(jsonPath("$.totalAmount").value(20000.00))
                .andExpect(jsonPath("$.itemsOriginalTotal").value(30000.00))
                .andExpect(jsonPath("$.promotionsDiscountTotal").value(10000.00));

        // La vista previa del invitado (sin sesion) coincide con el carrito de la cuenta.
        mockMvc.perform(post("/api/carts/guest/preview")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"productVariantId\":\"" + vino.getExternalId() + "\",\"quantity\":3}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cart.cartItems[0].lineTotal").value(20000.00))
                .andExpect(jsonPath("$.cart.cartItems[0].discountAmount").value(10000.00))
                .andExpect(jsonPath("$.cart.cartItems[0].promotionDetail").value("2x1"))
                .andExpect(jsonPath("$.cart.totalAmount").value(20000.00))
                .andExpect(jsonPath("$.cart.itemsOriginalTotal").value(30000.00))
                .andExpect(jsonPath("$.cart.promotionsDiscountTotal").value(10000.00));

        String body = checkout(token, UUID.randomUUID().toString(), "20000.00")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.total").value(20000.00))
                .andExpect(jsonPath("$.itemsOriginalTotal").value(30000.00))
                .andExpect(jsonPath("$.promotionsDiscountTotal").value(10000.00))
                .andExpect(jsonPath("$.items[0].quantity").value(3))
                .andExpect(jsonPath("$.items[0].originalUnitPrice").value(10000.00))
                .andExpect(jsonPath("$.items[0].originalTotal").value(30000.00))
                .andExpect(jsonPath("$.items[0].discountAmount").value(10000.00))
                .andExpect(jsonPath("$.items[0].subtotal").value(20000.00))
                .andExpect(jsonPath("$.items[0].priceSource").value("PROMOTION"))
                .andExpect(jsonPath("$.items[0].promotionName").value("Fin de semana"))
                .andExpect(jsonPath("$.items[0].promotionDetail").value("2x1"))
                // referencial: 20.000 / 3 = 6.666,67 (y 6.666,67 x 3 = 20.000,01: el subtotal NO sale de aca)
                .andExpect(jsonPath("$.items[0].unitPrice").value(6666.67))
                .andReturn().getResponse().getContentAsString();

        String orderId = JsonPath.read(body, "$.externalId");

        OrderItemEntity stored = transaction().execute(status -> {
            OrderEntity order = orderRepository.findByExternalId(UUID.fromString(orderId)).orElseThrow();
            OrderItemEntity item = order.getItems().get(0);
            item.getSubtotal();
            return item;
        });
        assertThat(stored.getPromotionId()).isEqualTo(7L);
        assertThat(stored.getPriceSource()).isEqualTo(PriceSource.PROMOTION);
        assertThat(stored.getSubtotal()).isEqualByComparingTo("20000.00");

        // El historial no depende de la promocion: si despues desaparece, el pedido conserva sus importes.
        rules.clear();

        getOrder(token, orderId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(20000.00))
                .andExpect(jsonPath("$.items[0].subtotal").value(20000.00))
                .andExpect(jsonPath("$.items[0].discountAmount").value(10000.00))
                .andExpect(jsonPath("$.items[0].promotionName").value("Fin de semana"))
                .andExpect(jsonPath("$.items[0].promotionDetail").value("2x1"));

        // El stock se descuenta por las 3 unidades llevadas (el 2x1 solo cambia el precio).
        assertThat(currentStock(vino)).isEqualTo(10 - 3);
    }

    // ------------------------------------------------------------------ minorista y mayorista

    @Test
    void retail_savesTheBreakdownWithZeroDiscountAndNoPromotion() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity vino = wine("1500.50", 10);
        addItem(token, vino, 2).andExpect(status().isOk());

        checkout(token, UUID.randomUUID().toString(), null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.total").value(3001.00))
                .andExpect(jsonPath("$.itemsOriginalTotal").value(3001.00))
                .andExpect(jsonPath("$.promotionsDiscountTotal").value(0))
                .andExpect(jsonPath("$.items[0].originalUnitPrice").value(1500.50))
                .andExpect(jsonPath("$.items[0].discountAmount").value(0))
                .andExpect(jsonPath("$.items[0].subtotal").value(3001.00))
                .andExpect(jsonPath("$.items[0].priceSource").value("RETAIL"))
                .andExpect(jsonPath("$.items[0].promotionName").value(nullValue()))
                .andExpect(jsonPath("$.items[0].promotionDetail").value(nullValue()));
    }

    @Test
    void wholesale_isAnOriginOfThePrice_andItsSavingIsReportedAgainstTheRetailPrice() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity vino = wine("10000.00", 20);
        setWholesale(vino, "8500.00", 5);
        addItem(token, vino, 5).andExpect(status().isOk());

        getCart(token)
                .andExpect(jsonPath("$.cartItems[0].priceSource").value("WHOLESALE"))
                .andExpect(jsonPath("$.cartItems[0].discountAmount").value(7500.00))
                .andExpect(jsonPath("$.cartItems[0].lineTotal").value(42500.00))
                .andExpect(jsonPath("$.cartItems[0].promotionName").value(nullValue()));

        checkout(token, UUID.randomUUID().toString(), "42500")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.total").value(42500.00))
                .andExpect(jsonPath("$.itemsOriginalTotal").value(50000.00))
                .andExpect(jsonPath("$.promotionsDiscountTotal").value(7500.00))
                .andExpect(jsonPath("$.items[0].priceSource").value("WHOLESALE"))
                .andExpect(jsonPath("$.items[0].promotionName").value(nullValue()));
    }

    @Test
    void severalLinesWithDifferentOrigins_addUpInTheOrder() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity promo = wine("10000.00", 20);
        ProductVariantEntity wholesale = wine("1000.00", 20);
        ProductVariantEntity retail = wine("500.00", 20);
        setWholesale(wholesale, "800.00", 10);
        rules.put(promo.getExternalId(), List.of(PromotionRule.buyXPayY(3L, "3x2", 3, 2)));

        addItem(token, promo, 3).andExpect(status().isOk());       // paga 20.000 de 30.000
        addItem(token, wholesale, 10).andExpect(status().isOk());  // 8.000 de 10.000
        addItem(token, retail, 1).andExpect(status().isOk());      // 500

        checkout(token, UUID.randomUUID().toString(), "28500.00")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.items", hasSize(3)))
                .andExpect(jsonPath("$.total").value(28500.00))
                .andExpect(jsonPath("$.itemsOriginalTotal").value(40500.00))
                .andExpect(jsonPath("$.promotionsDiscountTotal").value(12000.00));
    }

    // ------------------------------------------------------------------ expectedTotal

    @Test
    void expectedTotal_thatNoLongerMatches_createsNothing_andKeepsTheCartAndTheStock() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity vino = wine("10000.00", 10);
        int stockBefore = currentStock(vino);

        // El cliente ve 20.000 (hay 2x1)...
        rules.put(vino.getExternalId(), List.of(PromotionRule.buyXPayY(7L, "Fin de semana", 2, 1)));
        addItem(token, vino, 3).andExpect(status().isOk());
        getCart(token).andExpect(jsonPath("$.totalAmount").value(20000.00));

        // ...y la promocion vence antes de confirmar.
        rules.clear();

        checkout(token, UUID.randomUUID().toString(), "20000.00")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CHECKOUT_PRICE_CHANGED"))
                .andExpect(jsonPath("$.expectedTotal").value(20000.00))
                .andExpect(jsonPath("$.currentTotal").value(30000.00))
                .andExpect(jsonPath("$.message").value(containsString("precios cambiaron")));

        mockMvc.perform(get("/api/orders/user").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)));
        getCart(token)
                .andExpect(jsonPath("$.cartItems", hasSize(1)))
                .andExpect(jsonPath("$.cartItems[0].quantity").value(3))
                .andExpect(jsonPath("$.totalAmount").value(30000.00));
        assertThat(currentStock(vino)).isEqualTo(stockBefore);

        // Con el total nuevo, que es el que ahora ve el cliente, se confirma.
        checkout(token, UUID.randomUUID().toString(), "30000.00")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.total").value(30000.00));
    }

    @Test
    void expectedTotal_isOptionalOnTheServer_andIgnoresTrailingZeros() throws Exception {
        ProductVariantEntity vino = wine("100.00", 50);

        String withoutExpected = registerCustomer();
        addItem(withoutExpected, vino, 2).andExpect(status().isOk());
        checkout(withoutExpected, UUID.randomUUID().toString(), null).andExpect(status().isCreated());

        String withScaleZero = registerCustomer();
        addItem(withScaleZero, vino, 2).andExpect(status().isOk());
        checkout(withScaleZero, UUID.randomUUID().toString(), "200").andExpect(status().isCreated());

        String withScaleFour = registerCustomer();
        addItem(withScaleFour, vino, 2).andExpect(status().isOk());
        checkout(withScaleFour, UUID.randomUUID().toString(), "200.0000").andExpect(status().isCreated());
    }

    @Test
    void expectedTotal_withAnInvalidValue_isABadRequest_andNothingIsCreated() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity vino = wine("100.00", 10);
        addItem(token, vino, 1).andExpect(status().isOk());

        checkout(token, UUID.randomUUID().toString(), "-1").andExpect(status().isBadRequest());
        checkout(token, UUID.randomUUID().toString(), "100.001").andExpect(status().isBadRequest());
        checkout(token, UUID.randomUUID().toString(), "cien").andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/orders/user").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$.content", hasSize(0)));
        assertThat(currentStock(vino)).isEqualTo(10);
    }

    @Test
    void anIdempotentRetry_returnsTheExistingOrder_evenWithAStaleExpectedTotal() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity vino = wine("10000.00", 10);
        rules.put(vino.getExternalId(), List.of(PromotionRule.buyXPayY(7L, "Fin de semana", 2, 1)));
        addItem(token, vino, 3).andExpect(status().isOk());
        String key = UUID.randomUUID().toString();

        String first = checkout(token, key, "20000.00").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        rules.clear();

        // Reintento (por ejemplo, tras un corte de red) con el mismo Idempotency-Key: mismo pedido, sin comparar totales.
        checkout(token, key, "30000.00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.externalId").value(JsonPath.<String>read(first, "$.externalId")))
                .andExpect(jsonPath("$.total").value(20000.00));
    }

    // ------------------------------------------------------------------ historicos y coherencia

    @Test
    void aHistoricalOrderWithoutBreakdown_isReturnedAsBefore_withNullBreakdownFields() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity vino = wine("100.00", 10);
        String email = userEmailOf(token);

        UUID orderId = transaction().execute(status -> {
            UserEntity user = userRepository.findByEmail(email).orElseThrow();
            OrderEntity order = OrderEntity.builder()
                    .user(user)
                    .total(new BigDecimal("250.00"))
                    .createdAt(LocalDateTime.now())
                    .status(OrderStatus.PAID)
                    .deliveryType(DeliveryType.PICKUP)
                    .build();
            order.setItems(new ArrayList<>(List.of(OrderItemEntity.builder()
                    .order(order)
                    .productVariant(productVariantRepository.getReferenceById(vino.getId()))
                    .quantity(2)
                    .unitPrice(new BigDecimal("125.00"))
                    .subtotal(new BigDecimal("250.00"))
                    .build())));
            return orderRepository.save(order).getExternalId();
        });

        getOrder(token, orderId.toString())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(250.00))
                .andExpect(jsonPath("$.itemsOriginalTotal").value(nullValue()))
                .andExpect(jsonPath("$.promotionsDiscountTotal").value(nullValue()))
                .andExpect(jsonPath("$.items[0].unitPrice").value(125.00))
                .andExpect(jsonPath("$.items[0].subtotal").value(250.00))
                .andExpect(jsonPath("$.items[0].originalUnitPrice").value(nullValue()))
                .andExpect(jsonPath("$.items[0].discountAmount").value(nullValue()))
                .andExpect(jsonPath("$.items[0].priceSource").value(nullValue()))
                .andExpect(jsonPath("$.items[0].promotionName").value(nullValue()));
    }

    @Test
    void promotionId_cannotBePersistedWhenThePriceSourceIsNotPromotion() {
        ProductVariantEntity vino = wine("100.00", 10);
        UserEntity user = createBuyerWithCart(vino, 1);

        assertThatThrownBy(() -> transaction().executeWithoutResult(status -> {
            OrderEntity order = OrderEntity.builder()
                    .user(user)
                    .total(new BigDecimal("100.00"))
                    .itemsOriginalTotal(new BigDecimal("100.00"))
                    .promotionsDiscountTotal(BigDecimal.ZERO)
                    .createdAt(LocalDateTime.now())
                    .status(OrderStatus.PENDING_PAYMENT)
                    .deliveryType(DeliveryType.PICKUP)
                    .build();
            order.setItems(new ArrayList<>(List.of(OrderItemEntity.builder()
                    .order(order)
                    .productVariant(productVariantRepository.getReferenceById(vino.getId()))
                    .quantity(1)
                    .unitPrice(new BigDecimal("100.00"))
                    .subtotal(new BigDecimal("100.00"))
                    .originalUnitPrice(new BigDecimal("100.00"))
                    .discountAmount(BigDecimal.ZERO)
                    .priceSource(PriceSource.RETAIL)
                    .promotionId(99L)
                    .build())));
            orderRepository.saveAndFlush(order);
        })).hasStackTraceContaining("promotion_id solo puede informarse cuando price_source es PROMOTION");
    }

    @Test
    void everyOrderCreatedThroughCheckout_hasAConsistentBreakdown() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity promo = wine("333.33", 50);
        ProductVariantEntity other = wine("77.77", 50);
        rules.put(promo.getExternalId(), List.of(
                PromotionRule.percentOff(1L, "15 por ciento", new BigDecimal("15")),
                PromotionRule.buyXPayY(2L, "4x3", 4, 3)));

        addItem(token, promo, 7).andExpect(status().isOk());
        addItem(token, other, 3).andExpect(status().isOk());

        String body = checkout(token, UUID.randomUUID().toString(), null).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        BigDecimal total = new BigDecimal(JsonPath.read(body, "$.total").toString());
        BigDecimal original = new BigDecimal(JsonPath.read(body, "$.itemsOriginalTotal").toString());
        BigDecimal discounts = new BigDecimal(JsonPath.read(body, "$.promotionsDiscountTotal").toString());
        assertThat(original.subtract(discounts)).isEqualByComparingTo(total);

        BigDecimal sumSubtotals = BigDecimal.ZERO;
        for (int i = 0; i < 2; i++) {
            BigDecimal subtotal = new BigDecimal(JsonPath.read(body, "$.items[" + i + "].subtotal").toString());
            BigDecimal list = new BigDecimal(JsonPath.read(body, "$.items[" + i + "].originalUnitPrice").toString());
            BigDecimal discount = new BigDecimal(JsonPath.read(body, "$.items[" + i + "].discountAmount").toString());
            int quantity = JsonPath.read(body, "$.items[" + i + "].quantity");
            // lista x cantidad - descuento = subtotal, sin usar unit_price.
            assertThat(list.multiply(BigDecimal.valueOf(quantity)).subtract(discount)).isEqualByComparingTo(subtotal);
            sumSubtotals = sumSubtotals.add(subtotal);
        }
        assertThat(sumSubtotals).isEqualByComparingTo(total);
    }

    private String userEmailOf(String token) throws Exception {
        String body = mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.email");
    }
}
