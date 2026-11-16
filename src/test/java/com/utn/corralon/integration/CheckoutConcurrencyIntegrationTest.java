package com.utn.corralon.integration;

import com.utn.corralon.exception.BusinessRuleException;
import com.utn.corralon.features.cart.dto.CheckoutResultDTO;
import com.utn.corralon.features.cart.service.ICartService;
import com.utn.corralon.features.order.enums.CancellationReason;
import com.utn.corralon.features.order.enums.DeliveryType;
import com.utn.corralon.features.order.service.IOrderLifecycleService;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.stockMovement.entity.StockMovementEntity;
import com.utn.corralon.features.stockMovement.enums.StockMovementType;
import com.utn.corralon.features.user.entity.UserEntity;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;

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

/**
 * STK-01 y STK-04. Compras y cancelaciones simultaneas sobre la misma
 * variante contra un MySQL real. Cada escenario se repite porque depende de
 * como se intercalan los hilos.
 */
class CheckoutConcurrencyIntegrationTest extends AbstractMySqlIntegrationTest {

    @Autowired
    private ICartService cartService;

    @Autowired
    private IOrderLifecycleService orderLifecycleService;

    @RepeatedTest(10)
    void lastUnit_twoBuyersCheckingOutAtTheSameTime_onlyOneOrderIsCreated() throws Exception {
        assertNoOverselling(1, 2);
    }

    @RepeatedTest(5)
    void threeUnits_tenBuyersCheckingOutAtTheSameTime_onlyThreeOrdersAreCreated() throws Exception {
        assertNoOverselling(3, 10);
    }

    @RepeatedTest(10)
    void cancellationAndSaleAtTheSameTime_keepTheStockConsistent() throws Exception {
        ProductVariantEntity variant = createVariant(5);
        UserEntity firstBuyer = createBuyerWithCart(variant, 2);
        UserEntity secondBuyer = createBuyerWithCart(variant, 1);

        UUID orderId = checkout(firstBuyer).getOrder().getExternalId();
        assertThat(currentStock(variant)).isEqualTo(3);

        List<Object> outcomes = runAtTheSameTime(List.<Callable<Object>>of(
                () -> orderLifecycleService.cancelPendingOrder(
                        orderId, CancellationReason.USER_CANCELLED, null),
                () -> checkout(secondBuyer)
        ));

        assertThat(outcomes).noneMatch(Throwable.class::isInstance);

        // 5 iniciales - 2 vendidas + 2 devueltas - 1 vendida
        assertThat(currentStock(variant)).isEqualTo(4);
        assertMovementsMatchStock(variant, 5);
    }

    private void assertNoOverselling(int stock, int buyers) throws Exception {
        ProductVariantEntity variant = createVariant(stock);

        List<Callable<Object>> checkouts = new ArrayList<>();
        for (int i = 0; i < buyers; i++) {
            UserEntity buyer = createBuyerWithCart(variant, 1);
            checkouts.add(() -> checkout(buyer));
        }

        List<Object> outcomes = runAtTheSameTime(checkouts);

        List<Object> orders = outcomes.stream()
                .filter(CheckoutResultDTO.class::isInstance)
                .toList();
        List<Object> rejections = outcomes.stream()
                .filter(Throwable.class::isInstance)
                .toList();

        assertThat(orders).as("pedidos creados con stock %d", stock).hasSize(stock);
        assertThat(rejections).hasSize(buyers - stock);
        // El perdedor de la carrera ve el stock real bajo lock y recibe un
        // rechazo que nombra el producto sin stock.
        assertThat(rejections).allSatisfy(rejection -> assertThat(rejection)
                .isInstanceOf(BusinessRuleException.class)
                .extracting(r -> ((Throwable) r).getMessage())
                .asString()
                .contains("No se puede finalizar la compra")
                .contains("no tiene stock disponible"));

        assertThat(currentStock(variant)).isZero();

        List<StockMovementEntity> sales = movementsOf(variant).stream()
                .filter(movement -> movement.getType() == StockMovementType.SALE)
                .toList();
        assertThat(sales).as("movimientos de venta").hasSize(stock);
        assertMovementsMatchStock(variant, stock);
    }

    /** El stock final debe ser el inicial mas la suma de todos los movimientos. */
    private void assertMovementsMatchStock(ProductVariantEntity variant, int initialStock) {
        int delta = movementsOf(variant).stream()
                .mapToInt(movement -> switch (movement.getType()) {
                    case SALE -> -movement.getQuantity();
                    default -> movement.getQuantity();
                })
                .sum();

        assertThat(currentStock(variant))
                .as("stock inicial + movimientos")
                .isEqualTo(initialStock + delta);
    }

    private CheckoutResultDTO checkout(UserEntity buyer) {
        return cartService.checkout(
                buyer.getEmail(), null, DeliveryType.PICKUP, UUID.randomUUID().toString());
    }

    /**
     * Ejecuta las tareas en hilos distintos, liberandolas juntas. Devuelve el
     * resultado de cada una o la excepcion que lanzo.
     */
    private List<Object> runAtTheSameTime(List<? extends Callable<?>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch go = new CountDownLatch(1);

        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<?> task : tasks) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    try {
                        return task.call();
                    } catch (Throwable error) {
                        return error;
                    }
                }));
            }

            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            List<Object> outcomes = new ArrayList<>();
            for (Future<Object> future : futures) {
                outcomes.add(future.get(120, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }
}
