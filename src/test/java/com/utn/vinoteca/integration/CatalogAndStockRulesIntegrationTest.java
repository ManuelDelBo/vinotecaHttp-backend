package com.utn.vinoteca.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.vinoteca.features.cart.service.ICartService;
import com.utn.vinoteca.features.order.enums.CancellationReason;
import com.utn.vinoteca.features.order.enums.DeliveryType;
import com.utn.vinoteca.features.order.service.IOrderLifecycleService;
import com.utn.vinoteca.features.product.entity.ProductEntity;
import com.utn.vinoteca.features.product.service.IProductService;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.features.stockMovement.entity.StockMovementEntity;
import com.utn.vinoteca.features.user.entity.UserEntity;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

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
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Etapa 4: disponibilidad en el catalogo publico, ajustes de stock,
 * informacion de movimientos, reactivacion de productos y desactivaciones
 * concurrentes con compras.
 */
class CatalogAndStockRulesIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired
    private ICartService cartService;

    @Autowired
    private IOrderLifecycleService orderLifecycleService;

    @Autowired
    private IProductService productService;

    // ------------------------------------------------ catalogo publico

    @Test
    void catalog_listsAvailableProductsFirst_keepsOutOfStockVisible_andHidesProductsWithoutActiveVariants()
            throws Exception {
        // Todos en la misma categoria para poder aislarlos con el filtro.
        ProductVariantEntity inStock = createVariant(4);
        UUID categoryId = productOf(inStock).getCategory().getExternalId();
        ProductVariantEntity outOfStock = createVariantInCategoryOf(inStock, 0, true);
        ProductVariantEntity withoutActiveVariants = createVariantInCategoryOf(inStock, 9, false);

        rename(inStock, "Zeta con stock");
        rename(outOfStock, "Alfa sin stock");
        rename(withoutActiveVariants, "Beta sin variantes activas");

        // Sin sesion. El que tiene stock va primero aunque alfabeticamente sea el ultimo.
        mockMvc.perform(get("/api/catalog/products").param("categoryId", categoryId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].name").value("Zeta con stock"))
                .andExpect(jsonPath("$.content[0].available").value(true))
                .andExpect(jsonPath("$.content[0].availableStock").value(4))
                .andExpect(jsonPath("$.content[1].name").value("Alfa sin stock"))
                .andExpect(jsonPath("$.content[1].available").value(false))
                .andExpect(jsonPath("$.content[1].availableStock").value(0))
                // Sin stock, pero activo y con el precio de su variante activa mas economica.
                .andExpect(jsonPath("$.content[1].active").value(true))
                .andExpect(jsonPath("$.content[1].minPrice").value(100.00));

        // La busqueda de gestion sigue mostrando los tres.
        mockMvc.perform(get("/api/products/search").param("categoryId", categoryId.toString()))
                .andExpect(jsonPath("$.content", hasSize(3)));
    }

    @Test
    void catalog_countsEveryActiveVariant_andFollowsReservationsCancellationsAndExpirations() throws Exception {
        ProductVariantEntity small = createVariant(1);
        ProductVariantEntity large = addVariant(small, "1500 ml", "180.00", 1, true);
        addVariant(small, "Edicion vieja", "50.00", 30, false);
        UUID categoryId = productOf(small).getCategory().getExternalId();

        // Dos unidades entre las variantes activas; la inactiva no suma.
        expectAvailability(categoryId, true, 2, 100.00);

        // Un pedido pendiente reserva una variante: sigue habiendo de la otra.
        UserEntity firstBuyer = createBuyerWithCart(small, 1);
        UUID firstOrder = checkout(firstBuyer);
        expectAvailability(categoryId, true, 1, 180.00);

        // Otro pedido pendiente reserva lo que quedaba: sin stock disponible,
        // pero visible y con el precio de su variante activa mas economica.
        UserEntity secondBuyer = createBuyerWithCart(large, 1);
        UUID secondOrder = checkout(secondBuyer);
        expectAvailability(categoryId, false, 0, 100.00);

        // Una cancelacion libera stock y el producto vuelve a estar disponible.
        orderLifecycleService.cancelPendingOrder(firstOrder, CancellationReason.USER_CANCELLED, null);
        expectAvailability(categoryId, true, 1, 100.00);

        // El vencimiento del plazo de pago tambien.
        assertThat(orderLifecycleService.expireIfDue(secondOrder, LocalDateTime.now().plusHours(2))).isTrue();
        expectAvailability(categoryId, true, 2, 100.00);
    }

    // ------------------------------------------------ ajustes y movimientos

    @Test
    void adjustment_isRejectedWhenTheStockChangedSinceItWasPrepared() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = createVariant(10);

        // El administrador veia 10 y quiere dejarlo en 7 (-3), pero se vendieron 2.
        UserEntity buyer = createBuyerWithCart(variant, 2);
        checkout(buyer);

        adjust(admin, variant, "-3", "10")
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("ahora es 8")));
        assertThat(currentStock(variant)).isEqualTo(8);

        // Con el valor actual confirmado, se aplica.
        adjust(admin, variant, "-1", "8").andExpect(status().isOk()).andExpect(jsonPath("$.stock").value(7));

        // Sin stock esperado se mantiene el comportamiento anterior.
        adjust(admin, variant, "3", null).andExpect(status().isOk()).andExpect(jsonPath("$.stock").value(10));
    }

    @Test
    void integerFields_rejectDecimalsInsteadOfTruncatingThem() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = createVariant(10);
        UUID productId = productOf(variant).getExternalId();

        adjust(admin, variant, "2.5", null).andExpect(status().isBadRequest());
        adjust(admin, variant, "2", "9.5").andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/product-variants")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(variantJson("Nueva", "1.5", "null", productId)))
                .andExpect(status().isBadRequest());

        mockMvc.perform(put("/api/product-variants/{id}", variant.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(variantJson("750 ml", "10", "2.5", productId)))
                .andExpect(status().isBadRequest());

        assertThat(currentStock(variant)).isEqualTo(10);
    }

    @Test
    void movements_exposeTheirEffectTheResultingStockAndTheOrder() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = createVariant(10);

        UserEntity buyer = createBuyerWithCart(variant, 3);
        UUID orderId = checkout(buyer);
        adjust(admin, variant, "-2", "7").andExpect(status().isOk());

        String body = mockMvc.perform(get("/api/stock-movements/variant/{id}", variant.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        List<Integer> saleEffect = JsonPath.read(body, "$.content[?(@.type == 'SALE')].signedQuantity");
        List<Integer> saleResult = JsonPath.read(body, "$.content[?(@.type == 'SALE')].resultingStock");
        List<String> saleOrder = JsonPath.read(body, "$.content[?(@.type == 'SALE')].orderExternalId");
        List<Integer> adjustmentEffect = JsonPath.read(body, "$.content[?(@.type == 'ADJUSTMENT')].signedQuantity");
        List<Integer> adjustmentResult = JsonPath.read(body, "$.content[?(@.type == 'ADJUSTMENT')].resultingStock");
        List<String> adjustmentReason = JsonPath.read(body, "$.content[?(@.type == 'ADJUSTMENT')].reason");

        assertThat(saleEffect).containsExactly(-3);
        assertThat(saleResult).containsExactly(7);
        assertThat(saleOrder).containsExactly(orderId.toString());
        assertThat(adjustmentEffect).containsExactly(-2);
        assertThat(adjustmentResult).containsExactly(5);
        assertThat(adjustmentReason).containsExactly("Correccion de inventario");
    }

    // ------------------------------------------------ reactivacion

    @Test
    void activatingAProduct_reactivatesItsVariantsOnlyWhenAsked() throws Exception {
        String admin = adminToken();
        ProductVariantEntity first = createVariant(5);
        ProductVariantEntity second = addVariant(first, "1500 ml", "180.00", 5, true);
        ProductEntity product = productOf(first);

        productService.delete(product.getExternalId());
        assertThat(reload(first).getActive()).isFalse();
        assertThat(reload(second).getActive()).isFalse();

        // Sin pedirlo, las variantes quedan como estaban.
        mockMvc.perform(patch("/api/products/{id}/activate", product.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNoContent());
        assertThat(reload(first).getActive()).isFalse();

        productService.delete(product.getExternalId());

        mockMvc.perform(patch("/api/products/{id}/activate", product.getExternalId())
                        .param("activateVariants", "true")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNoContent());
        assertThat(reload(first).getActive()).isTrue();
        assertThat(reload(second).getActive()).isTrue();
        // Desactivar y reactivar no altera el stock.
        assertThat(currentStock(first)).isEqualTo(5);
    }

    // ------------------------------------------------ STK-04

    @RepeatedTest(10)
    void deactivatingAProductWhileItsVariantsAreBeingBought_neverDeadlocksNorLosesStock() throws Exception {
        ProductVariantEntity first = createVariant(5);
        ProductVariantEntity second = addVariant(first, "1500 ml", "180.00", 5, true);
        ProductEntity product = productOf(first);

        UserEntity buyer = createBuyerWithCart(first, 1);
        addToCart(buyer, second, 1);

        List<Object> outcomes = runAtTheSameTime(List.<Callable<Object>>of(
                () -> productService.delete(product.getExternalId()),
                () -> checkout(buyer)
        ));

        // La baja siempre se concreta. La compra puede concretarse (llego
        // antes) o rechazarse porque el producto ya no esta disponible, pero
        // ninguna de las dos falla por un interbloqueo.
        assertThat(outcomes).noneMatch(outcome -> outcome instanceof Throwable error
                && !(error instanceof com.utn.vinoteca.exception.BusinessRuleException));
        assertThat(reload(first).getActive()).isFalse();
        assertThat(reload(second).getActive()).isFalse();

        boolean purchased = outcomes.stream().anyMatch(UUID.class::isInstance);
        int expectedStock = purchased ? 4 : 5;
        assertThat(currentStock(first)).isEqualTo(expectedStock);
        assertThat(currentStock(second)).isEqualTo(expectedStock);
        assertThat(saleUnits(first)).isEqualTo(5 - expectedStock);
    }

    // ------------------------------------------------ helpers

    private void expectAvailability(UUID categoryId, boolean available, int stock, double minPrice) throws Exception {
        mockMvc.perform(get("/api/catalog/products").param("categoryId", categoryId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].available").value(available))
                .andExpect(jsonPath("$.content[0].availableStock").value(stock))
                .andExpect(jsonPath("$.content[0].minPrice").value(minPrice));
    }

    /** Otro producto, con una variante, en la misma categoria que el de referencia. */
    private ProductVariantEntity createVariantInCategoryOf(ProductVariantEntity reference, int stock, boolean active) {
        ProductVariantEntity created = createVariant(stock);

        transaction().executeWithoutResult(status -> {
            ProductEntity referenceProduct =
                    productVariantRepository.findById(reference.getId()).orElseThrow().getProduct();
            ProductVariantEntity variant = productVariantRepository.findById(created.getId()).orElseThrow();
            variant.getProduct().setCategory(referenceProduct.getCategory());
            variant.setActive(active);
        });

        return created;
    }

    private void rename(ProductVariantEntity variant, String productName) {
        transaction().executeWithoutResult(status ->
                productVariantRepository.findById(variant.getId()).orElseThrow().getProduct().setName(productName));
    }

    private UUID checkout(UserEntity buyer) {
        return cartService.checkout(buyer.getEmail(), null, DeliveryType.PICKUP, UUID.randomUUID().toString())
                .getOrder().getExternalId();
    }

    private void addToCart(UserEntity buyer, ProductVariantEntity variant, int quantity) {
        transaction().executeWithoutResult(status -> {
            var cart = cartRepository.findByUser(userRepository.findById(buyer.getId()).orElseThrow()).orElseThrow();
            cart.addCartItem(com.utn.vinoteca.features.cart_item.entity.CartItemEntity.builder()
                    .productVariant(productVariantRepository.getReferenceById(variant.getId()))
                    .quantity(quantity)
                    .build());
        });
    }

    private int saleUnits(ProductVariantEntity variant) {
        return movementsOf(variant).stream()
                .filter(movement -> movement.getType()
                        == com.utn.vinoteca.features.stockMovement.enums.StockMovementType.SALE)
                .mapToInt(StockMovementEntity::getQuantity)
                .sum();
    }

    private org.springframework.test.web.servlet.ResultActions adjust(
            String token, ProductVariantEntity variant, String quantity, String expectedStock) throws Exception {
        String expected = expectedStock == null ? "" : ", \"expectedStock\": " + expectedStock;

        return mockMvc.perform(post("/api/product-variants/stock/adjustment")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\": " + quantity + ", \"reason\": \"Correccion de inventario\", \"variantId\": \""
                        + variant.getExternalId() + "\"" + expected + "}"));
    }

    private static String variantJson(String attribute, String stock, String wholesaleMinQty, UUID productId) {
        String wholesalePrice = "null".equals(wholesaleMinQty) ? "null" : "50.00";

        return """
                {
                  "attribute": "%s",
                  "price": 100.00,
                  "stock": %s,
                  "wholesalePrice": %s,
                  "wholesaleMinQty": %s,
                  "productId": "%s"
                }
                """.formatted(attribute, stock, wholesalePrice, wholesaleMinQty, productId);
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
