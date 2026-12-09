package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.config.AppTime;
import com.utn.corralon.features.auth.PermitEntity;
import com.utn.corralon.features.auth.PermitRepository;
import com.utn.corralon.features.auth.Permits;
import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.auth.RolesRepository;
import com.utn.corralon.features.orderItem.entity.OrderItemEntity;
import com.utn.corralon.features.payment.entity.ApprovalDateSource;
import com.utn.corralon.features.payment.entity.PaymentEntity;
import com.utn.corralon.features.payment.repository.PaymentRepository;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.CommandLineRunner;
import org.springframework.http.HttpHeaders;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Datos de la V12: aprobacion de pagos, snapshots de venta, fechas de alta, stock minimo y permisos. */
class StatsDataIntegrationTest extends AbstractPromotionIntegrationTest {

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private RolesRepository rolesRepository;

    @Autowired
    private PermitRepository permitRepository;

    @Autowired
    private List<CommandLineRunner> runners;

    @PersistenceContext
    private EntityManager entityManager;

    @AfterEach
    void restoreTheMinimum() throws Exception {
        putJson(adminToken(), "/api/stock-settings", "{\"lowStockThreshold\":10}").andExpect(status().isOk());
    }

    @Test
    void approval_isStampedOnce_inArgentineTime() throws Exception {
        ProductVariantEntity variant = createVariant(10);
        String customer = registerCustomer();
        String order = order(customer, variant, 1);
        assertThat(paymentOf(order)).isNull();
        pay(customer, order, 201);

        PaymentEntity payment = paymentOf(order);
        assertThat(payment.getApprovedAtSource()).isEqualTo(ApprovalDateSource.RECORDED);
        assertThat(payment.getApprovedAt()).isCloseTo(AppTime.now(), within(2, ChronoUnit.MINUTES));
        assertThat(payment.getCreatedAt()).isCloseTo(payment.getApprovedAt(), within(1, ChronoUnit.MINUTES));

        // La columna guarda la hora de pared de Argentina, sea cual sea la zona de la JVM (la suite tambien se corre
        // con -Duser.timezone=UTC).
        Object stored = transaction().execute(status -> entityManager
                .createNativeQuery("SELECT DATE_FORMAT(approved_at, '%Y-%m-%dT%H:%i:%s') FROM payments WHERE id = ?1")
                .setParameter(1, payment.getId()).getSingleResult());
        assertThat(LocalDateTime.parse(stored.toString())).isCloseTo(AppTime.now(), within(2, ChronoUnit.MINUTES));

        // Un segundo pago se rechaza y no mueve la fecha; aprobar de nuevo la entidad tampoco.
        pay(customer, order, 409);
        assertThat(paymentOf(order).getApprovedAt()).isEqualTo(payment.getApprovedAt());
        LocalDateTime first = payment.getApprovedAt();
        payment.approve(first.plusDays(3));
        assertThat(payment.getApprovedAt()).isEqualTo(first);
    }

    @Test
    void saleKeepsWhatTheProductAndPromotionWereThen() throws Exception {
        String admin = adminToken();
        ProductVariantEntity promoted = wine("1000");
        ProductVariantEntity plain = wine("500");
        ProductVariantEntity standalone = wine("800");
        String campaign = createCampaign(admin, "Campania " + shortId(), now().minusHours(1), now().plusDays(2));
        activatePromotion(admin, createPromotion(admin, promotionJson("En campania", "PERCENT_OFF", "10", null, null,
                now().minusHours(1), now().plusDays(1), campaign, variantsJson(promoted))));
        activateCampaign(admin, campaign);
        activatePromotion(admin, createPromotion(admin, promotionJson("Suelta", "PERCENT_OFF", "5", null, null,
                now().minusHours(1), now().plusDays(1), null, variantsJson(standalone))));

        String customer = registerCustomer();
        add(customer, plain, 1);
        add(customer, standalone, 1);
        String order = order(customer, promoted, 2);

        OrderItemEntity before = itemOf(order, promoted);
        var product = productOf(promoted);
        assertThat(before.getSnapshotRecordedAt()).isNotNull();
        assertThat(before.getProductIdSnapshot()).isEqualTo(product.getId());
        assertThat(before.getProductNameSnapshot()).isEqualTo(product.getName());
        assertThat(before.getCategoryNameSnapshot()).isEqualTo(product.getCategory().getName());
        assertThat(before.getBrandNameSnapshot()).isEqualTo(product.getBrand().getName());
        assertThat(before.getSupplierNameSnapshot()).isEqualTo(product.getSupplier().getName());
        assertThat(before.getCampaignIdSnapshot()).isNotNull();
        assertThat(before.getCampaignNameSnapshot()).startsWith("Campania ");

        // Sin promocion, o con una promocion sin campania: se sabe que no hubo campania.
        for (ProductVariantEntity variant : List.of(plain, standalone)) {
            OrderItemEntity item = itemOf(order, variant);
            assertThat(item.getSnapshotRecordedAt()).isNotNull();
            assertThat(item.getCampaignIdSnapshot()).isNull();
            assertThat(item.getCampaignNameSnapshot()).isNull();
        }
        assertThat(itemOf(order, plain).getPromotionId()).isNull();

        ProductVariantEntity other = createVariant(0);
        transaction().executeWithoutResult(status -> {
            var managed = productVariantRepository.findById(promoted.getId()).orElseThrow().getProduct();
            managed.getCategory().setName("Renombrada " + shortId());
            managed.getBrand().setName("Renombrada " + shortId());
            managed.getSupplier().setName("Renombrado " + shortId());
            var elsewhere = productVariantRepository.findById(other.getId()).orElseThrow().getProduct();
            managed.setName("Otro nombre " + shortId());
            managed.setSupplier(elsewhere.getSupplier());
            managed.setCategory(elsewhere.getCategory());
            managed.setBrand(elsewhere.getBrand());
            managed.setActive(false);
            entityManager.createQuery("UPDATE CampaignEntity c SET c.name = 'Campania renombrada' WHERE c.id = :id")
                    .setParameter("id", before.getCampaignIdSnapshot()).executeUpdate();
        });

        assertThat(itemOf(order, promoted)).usingRecursiveComparison()
                .comparingOnlyFields("productIdSnapshot", "productNameSnapshot", "categoryIdSnapshot",
                        "categoryNameSnapshot", "brandIdSnapshot", "brandNameSnapshot", "supplierIdSnapshot",
                        "supplierNameSnapshot", "campaignIdSnapshot", "campaignNameSnapshot", "snapshotRecordedAt",
                        "promotionNameSnapshot", "originalUnitPrice", "discountAmount", "subtotal")
                .isEqualTo(before);

        // Nada de esto sale en la respuesta del pedido.
        String body = mockMvc.perform(get("/api/orders/{id}", order).header(HttpHeaders.AUTHORIZATION, bearer(customer)))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("supplier", "Snapshot", before.getSupplierNameSnapshot());
    }

    @Test
    void productsAndVariants_recordWhenTheyWereCreated_andNeverChangeIt() {
        ProductVariantEntity variant = createVariant(1);
        LocalDateTime created = reload(variant).getCreatedAt();

        assertThat(created).isCloseTo(AppTime.now(), within(2, ChronoUnit.MINUTES));
        assertThat(productOf(variant).getCreatedAt()).isCloseTo(AppTime.now(), within(2, ChronoUnit.MINUTES));

        transaction().executeWithoutResult(status -> {
            ProductVariantEntity stored = productVariantRepository.findById(variant.getId()).orElseThrow();
            stored.setCreatedAt(null);
            stored.setAttribute("1 L");
        });
        assertThat(reload(variant).getCreatedAt()).isEqualTo(created);
    }

    @Test
    void minimumStock_isSetByAdministrators_andDrivesTheAlerts() throws Exception {
        String admin = adminToken();
        String employee = employeeToken();
        String customer = registerCustomer();
        ProductVariantEntity variant = createVariant(12);
        ProductVariantEntity inactive = addVariant(variant, "Inactiva", "100", 0, false);

        mockMvc.perform(get("/api/stock-settings").header(HttpHeaders.AUTHORIZATION, bearer(employee)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lowStockThreshold").value(10));
        int lowWithTen = lowStockCount(employee, 10);

        putJson(employee, "/api/stock-settings", "{\"lowStockThreshold\":13}").andExpect(status().isForbidden());
        putJson(customer, "/api/stock-settings", "{\"lowStockThreshold\":13}").andExpect(status().isForbidden());
        mockMvc.perform(get("/api/stock-settings").header(HttpHeaders.AUTHORIZATION, bearer(customer)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/stock-settings")).andExpect(status().isUnauthorized());
        putJson(admin, "/api/stock-settings", "{\"lowStockThreshold\":-1}").andExpect(status().isBadRequest());
        putJson(admin, "/api/stock-settings", "{}").andExpect(status().isBadRequest());

        // El limite cuenta: con minimo 11 la variante de 12 no esta baja; con minimo 12, si.
        putJson(admin, "/api/stock-settings", "{\"lowStockThreshold\":11}").andExpect(status().isOk());
        int lowWithEleven = lowStockCount(employee, 11);
        assertThat(lowWithEleven).isGreaterThanOrEqualTo(lowWithTen);
        putJson(admin, "/api/stock-settings", "{\"lowStockThreshold\":12}").andExpect(status().isOk());
        assertThat(lowStockCount(employee, 12)).isGreaterThan(lowWithEleven);
        putJson(admin, "/api/stock-settings", "{\"lowStockThreshold\":0}").andExpect(status().isOk());
        // Con minimo 0 solo avisan las variantes activas sin stock.
        assertThat((long) lowStockCount(employee, 0)).isEqualTo(((Number) transaction().execute(status -> entityManager
                .createQuery("SELECT COUNT(v) FROM ProductVariantEntity v WHERE v.active = true AND v.stock <= 0")
                .getSingleResult())).longValue());

        assertThat(currentStock(variant)).isEqualTo(12);
        assertThat(currentStock(inactive)).isZero();
        assertThat(((Number) transaction().execute(status -> entityManager
                .createQuery("SELECT COUNT(s) FROM StockSettingsEntity s").getSingleResult())).intValue()).isEqualTo(1);
    }

    @Test
    void statsPermission_forAdminAndEmployee_profitabilityOnlyForAdmin_andStartupDoesNotDuplicate() throws Exception {
        long permits = permitRepository.count();
        int employeePermits = permitsOf(Roles.ROLE_EMPLOYEE).size();
        for (CommandLineRunner runner : runners) {
            if (runner.getClass().getName().contains("SecurityDataInitializer")) {
                runner.run();
            }
        }

        assertThat(permitRepository.count()).isEqualTo(permits).isEqualTo(Permits.values().length);
        assertThat(permitsOf(Roles.ROLE_EMPLOYEE)).hasSize(employeePermits).doesNotHaveDuplicates()
                .contains(Permits.STATS_READ, Permits.COST_READ).doesNotContain(Permits.PROFITABILITY_READ);
        assertThat(permitsOf(Roles.ROLE_ADMIN)).contains(Permits.STATS_READ, Permits.COST_READ,
                Permits.PROFITABILITY_READ).doesNotHaveDuplicates();
        assertThat(permitsOf(Roles.ROLE_CUSTOMER)).doesNotContain(Permits.STATS_READ);
    }

    // ------------------------------------------------------------- ayudas

    private List<Permits> permitsOf(Roles role) {
        return transaction().execute(status -> rolesRepository.findByRole(role).orElseThrow().getPermits().stream()
                .map(PermitEntity::getPermit).toList());
    }

    private int lowStockCount(String token, int expectedThreshold) throws Exception {
        String body = mockMvc.perform(get("/api/product-variants/stock").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lowStockThreshold").value(expectedThreshold))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.lowStockCount");
    }

    private void add(String customer, ProductVariantEntity variant, int quantity) throws Exception {
        postJson(customer, "/api/carts/items",
                "{\"productVariantId\":\"" + variant.getExternalId() + "\",\"quantity\":" + quantity + "}")
                .andExpect(status().isOk());
    }

    private String order(String customer, ProductVariantEntity variant, int quantity) throws Exception {
        add(customer, variant, quantity);
        return JsonPath.read(mockMvc.perform(post("/api/carts/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .param("deliveryType", "PICKUP"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.externalId");
    }

    private void pay(String customer, String order, int expectedStatus) throws Exception {
        int result = postJson(customer, "/api/payments/pay",
                "{\"orderId\":\"" + order + "\",\"paymentMethod\":\"TRANSFER\"}").andReturn().getResponse().getStatus();
        if (expectedStatus == 409) {
            assertThat(result).isEqualTo(409);
        } else {
            assertThat(result).isBetween(200, 201);
            confirmPayment(order);
        }
    }

    private PaymentEntity paymentOf(String order) {
        return paymentRepository.findByOrder_ExternalId(UUID.fromString(order)).orElse(null);
    }

    private OrderItemEntity itemOf(String order, ProductVariantEntity variant) {
        return transaction().execute(status -> entityManager
                .createQuery("SELECT i FROM OrderItemEntity i WHERE i.order.externalId = :order "
                        + "AND i.productVariant.id = :variant", OrderItemEntity.class)
                .setParameter("order", UUID.fromString(order))
                .setParameter("variant", variant.getId())
                .getSingleResult());
    }
}
