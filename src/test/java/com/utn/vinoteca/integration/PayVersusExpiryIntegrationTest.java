package com.utn.vinoteca.integration;

import com.utn.vinoteca.features.payment.service.IPaymentService;
import com.utn.vinoteca.features.payment.entity.PaymentResolution;
import com.jayway.jsonpath.JsonPath;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.order.service.IOrderLifecycleService;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.features.stockMovement.entity.StockMovementEntity;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Carrera entre el pago de un pedido y su vencimiento. El pago y el proceso de
 * vencimiento toman el mismo bloqueo del pedido: gana uno solo, y el stock queda
 * coherente con el resultado (descontado si se pago, devuelto una sola vez si vencio).
 */
class PayVersusExpiryIntegrationTest extends AbstractHttpIntegrationTest {

    private static final int STOCK = 5;
    private static final int QUANTITY = 2;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private IOrderLifecycleService lifecycleService;

    @Autowired
    private IPaymentService paymentService;

    @RepeatedTest(8)
    void payingAndExpiringAtTheSameTime_leavesExactlyOneOutcome() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(STOCK);

        mockMvc.perform(post("/api/carts/items")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productVariantId\": \"" + variant.getExternalId() + "\", \"quantity\": " + QUANTITY + "}"));

        ResultActions checkout = mockMvc.perform(post("/api/carts/checkout")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .param("deliveryType", "PICKUP"));
        String orderId = JsonPath.read(checkout.andReturn().getResponse().getContentAsString(), "$.externalId");

        assertThat(currentStock(variant)).isEqualTo(STOCK - QUANTITY);

        // Todavia no vencio (el pago lo acepta), pero el proceso de vencimiento se
        // ejecuta con una hora de referencia posterior al plazo.
        LocalDateTime afterDeadline = LocalDateTime.now().plusHours(25);

        mockMvc.perform(post("/api/payments/pay")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\": \"" + orderId + "\", \"paymentMethod\": \"TRANSFER\"}"));

        List<Object> results = runAtTheSameTime(List.of(
                () -> paymentService.approve(UUID.fromString(orderId)),
                () -> lifecycleService.expireIfDue(UUID.fromString(orderId), afterDeadline)
        ));

        PaymentResolution approval = (PaymentResolution) results.get(0);
        boolean expired = (Boolean) results.get(1);

        OrderEntity order = transaction().execute(s -> orderRepository.findByExternalId(UUID.fromString(orderId)).orElseThrow());
        List<StockMovementEntity> movements = movementsOf(variant);
        long restorations = movements.stream().filter(m -> m.getQuantity() != null && m.getQuantity() > 0
                && m.getType() != null && m.getType().name().equals("CANCELLATION")).count();

        if (expired) {
            // Gano el vencimiento: la confirmacion llego tarde y el stock volvio una sola vez.
            assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
            assertThat(approval).isEqualTo(PaymentResolution.TOO_LATE);
            assertThat(currentStock(variant)).isEqualTo(STOCK);
            assertThat(restorations).isEqualTo(1);
        } else {
            // Gano el pago: el pedido esta pagado y el stock sigue descontado.
            assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
            assertThat(approval).isEqualTo(PaymentResolution.APPLIED);
            assertThat(currentStock(variant)).isEqualTo(STOCK - QUANTITY);
            assertThat(restorations).isZero();
        }
    }

    private List<Object> runAtTheSameTime(List<Callable<Object>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch go = new CountDownLatch(1);

        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<Object> task : tasks) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return task.call();
                }));
            }

            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            List<Object> results = new ArrayList<>();
            for (Future<Object> future : futures) {
                results.add(future.get(120, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
