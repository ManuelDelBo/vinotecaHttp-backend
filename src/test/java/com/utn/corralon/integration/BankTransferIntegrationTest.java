package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.config.AppTime;
import com.utn.corralon.features.order.entity.OrderEntity;
import com.utn.corralon.features.order.enums.OrderStatus;
import com.utn.corralon.features.order.repository.OrderRepository;
import com.utn.corralon.features.order.service.IOrderLifecycleService;
import com.utn.corralon.features.payment.entity.PaymentEntity;
import com.utn.corralon.features.payment.entity.PaymentResolution;
import com.utn.corralon.features.payment.entity.PaymentStatus;
import com.utn.corralon.features.payment.repository.PaymentRepository;
import com.utn.corralon.features.payment.service.IPaymentService;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.payment.dto.TransferSettingsRequestDTO;
import com.utn.corralon.features.payment.repository.TransferSettingsRepository;
import com.utn.corralon.features.payment.service.TransferSettingsService;
import org.junit.jupiter.api.BeforeEach;
import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.user.dto.UserRequestDTO;
import com.utn.corralon.features.user.service.IUserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Solicitud de pago por transferencia: datos, importe, plazo de 24 horas, vencimiento y seguridad. */
class BankTransferIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private IOrderLifecycleService lifecycleService;

    @Autowired
    private IPaymentService paymentService;

    @Autowired
    private IUserService userService;

    @Autowired
    private TransferSettingsRepository settingsRepository;

    @Autowired
    private TransferSettingsService settingsService;

    @BeforeEach
    void configureAccount() {
        save("prueba.alias");
    }

    private void save(String alias) {
        settingsService.update(new TransferSettingsRequestDTO(
                "Titular de Prueba", "Banco de Prueba", "0000000000000000000000", alias, "2235580912"), "nadie");
    }

    @Test
    void withoutAccountData_transferIsDisabled() throws Exception {
        settingsRepository.deleteAll();
        String token = registerCustomer();
        UUID order = order(token, createVariant(5));

        availability(token).andExpect(jsonPath("$.available").value(false));
        pay(token, order, "TRANSFER").andExpect(status().isConflict());

        assertThat(paymentRepository.findByOrder_ExternalId(order)).isEmpty();
        assertThat(window(order)).isEqualTo(Duration.ofMinutes(60));
        pay(token, order, "MERCADO_PAGO").andExpect(status().isConflict());
    }

    @Test
    void changingTheAccount_appliesToNewOrdersOnly_withoutRestarting() throws Exception {
        String token = registerCustomer();
        UUID before = order(token, createVariant(5));
        pay(token, before, "TRANSFER");

        save("alias.nuevo");
        UUID after = order(token, createVariant(5));
        pay(token, after, "TRANSFER");
        pay(token, before, "TRANSFER").andExpect(status().isOk());

        instructions(token, before).andExpect(jsonPath("$.alias").value("prueba.alias"));
        instructions(token, after).andExpect(jsonPath("$.alias").value("alias.nuevo"));
        availability(token).andExpect(jsonPath("$.available").value(true));
    }

    @Test
    void settings_onlyAdminsWrite_employeesRead_customersNeither() throws Exception {
        settingsRepository.deleteAll();
        String body = "{\"holder\":\"Titular\",\"bank\":\"Banco\",\"cbu\":\"1111111111111111111111\","
                + "\"alias\":\"alias.prueba\",\"whatsapp\":\"+54 9 223 558-0912\"}";
        String customer = registerCustomer();
        String employee = employeeToken();

        update(customer, body).andExpect(status().isForbidden());
        update(employee, body).andExpect(status().isForbidden());
        settings(customer).andExpect(status().isForbidden());
        settings(employee).andExpect(status().isOk()).andExpect(jsonPath("$.configured").value(false));

        update(adminToken(), body.replace("1111111111111111111111", "123")).andExpect(status().isBadRequest());
        update(adminToken(), body.replace("\"Titular\"", "\" \"")).andExpect(status().isBadRequest());
        assertThat(settingsRepository.count()).isZero();

        update(adminToken(), body).andExpect(status().isOk());
        settings(employee).andExpect(jsonPath("$.cbu").value("1111111111111111111111"))
                .andExpect(jsonPath("$.whatsapp").value("5492235580912"));
        assertThat(settingsRepository.count()).isEqualTo(1);
    }

    @Test
    void declaring_keepsEverythingPending_isRecordedOnce_andBlocksChangingMethod() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(5);
        UUID order = order(token, variant);
        pay(token, order, "TRANSFER");
        LocalDateTime deadline = stored(order).getExpiresAt();

        action(token, order, "declare").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
        LocalDateTime declared = payment(order).getTransferDeclaredAt();
        action(token, order, "declare").andExpect(status().isOk());

        assertThat(declared).isNotNull();
        assertThat(payment(order).getTransferDeclaredAt()).isEqualTo(declared);
        assertThat(stored(order).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(stored(order).getExpiresAt()).isEqualTo(deadline);
        action(token, order, "cancel").andExpect(status().isConflict());
        pay(token, order, "MERCADO_PAGO").andExpect(status().isConflict());
        instructions(token, order).andExpect(status().isOk()).andExpect(jsonPath("$.declaredAt").isNotEmpty());

        // Avisada dentro del plazo: no vence sola ni la puede cancelar el cliente.
        assertThat(lifecycleService.expireIfDue(order, deadline.plusDays(2))).isFalse();
        assertThat(orderRepository.findExpiredOrderExternalIds(OrderStatus.PENDING_PAYMENT, deadline.plusDays(2)))
                .doesNotContain(order);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> lifecycleService.cancelPendingOrder(
                        order, com.utn.corralon.features.order.enums.CancellationReason.USER_CANCELLED, null))
                .hasMessageContaining("comunicate con la vinoteca");
        assertThat(currentStock(variant)).isEqualTo(3);
    }

    @Test
    void cancellingTheTransfer_keepsOrderStockAndDeadline_andCannotBeApproved() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(5);
        UUID order = order(token, variant);
        pay(token, order, "TRANSFER");
        LocalDateTime deadline = stored(order).getExpiresAt();
        Long paymentId = payment(order).getId();

        action(token, order, "cancel").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
        LocalDateTime cancelled = payment(order).getTransferCancelledAt();
        action(token, order, "cancel").andExpect(status().isOk());

        assertThat(cancelled).isNotNull();
        assertThat(payment(order).getTransferCancelledAt()).isEqualTo(cancelled);
        assertThat(stored(order).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(stored(order).getExpiresAt()).isEqualTo(deadline);
        assertThat(currentStock(variant)).isEqualTo(3);
        assertThat(paymentService.approve(order)).isEqualTo(PaymentResolution.TOO_LATE);
        assertThat(stored(order).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        instructions(token, order).andExpect(status().isConflict());
        action(token, order, "declare").andExpect(status().isConflict());

        pay(token, order, "TRANSFER").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
        assertThat(payment(order).getId()).isEqualTo(paymentId);
        assertThat(stored(order).getExpiresAt()).isEqualTo(deadline);
    }

    @Test
    void declareAndCancel_areOnlyForTheOwner() throws Exception {
        String owner = registerCustomer();
        UUID order = order(owner, createVariant(5));
        pay(owner, order, "TRANSFER");
        String other = registerCustomer();

        action(other, order, "declare").andExpect(status().isForbidden());
        action(other, order, "cancel").andExpect(status().isForbidden());
        action(employeeToken(), order, "declare").andExpect(status().isForbidden());
    }

    @org.junit.jupiter.api.RepeatedTest(8)
    void declaringAndCancellingAtTheSameTime_leavesExactlyOneOutcome() throws Exception {
        String token = registerCustomer();
        UUID order = order(token, createVariant(5));
        pay(token, order, "TRANSFER");

        race(() -> action(token, order, "declare"), () -> action(token, order, "cancel"));

        PaymentEntity result = payment(order);
        if (result.getTransferDeclaredAt() != null) {
            assertThat(result.getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
            assertThat(result.getTransferCancelledAt()).isNull();
        } else {
            assertThat(result.getPaymentStatus()).isEqualTo(PaymentStatus.REJECTED);
            assertThat(result.getTransferCancelledAt()).isNotNull();
        }
        assertThat(stored(order).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
    }

    @org.junit.jupiter.api.RepeatedTest(8)
    void approvingAndCancellingAtTheSameTime_neverApprovesACancelledTransfer() throws Exception {
        String token = registerCustomer();
        UUID order = order(token, createVariant(5));
        pay(token, order, "TRANSFER");

        race(() -> paymentService.approve(order), () -> action(token, order, "cancel"));

        PaymentEntity result = payment(order);
        boolean paid = stored(order).getStatus() == OrderStatus.PAID;
        assertThat(result.getPaymentStatus()).isEqualTo(paid ? PaymentStatus.APPROVED : PaymentStatus.REJECTED);
        assertThat(result.getTransferCancelledAt() == null).isEqualTo(paid);
    }

    @org.junit.jupiter.api.RepeatedTest(5)
    void declaringTwiceAtTheSameTime_recordsOneDeclaration() throws Exception {
        String token = registerCustomer();
        UUID order = order(token, createVariant(5));
        pay(token, order, "TRANSFER");

        var answers = race(() -> declaredAt(token, order), () -> declaredAt(token, order));

        assertThat(answers.get(0)).isEqualTo(answers.get(1));
    }

    private String declaredAt(String token, UUID order) throws Exception {
        String body = action(token, order, "declare").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        // La base guarda microsegundos: se compara hasta ahi.
        return JsonPath.<String>read(body, "$.transferDeclaredAt").substring(0, 19);
    }

    private ResultActions action(String token, UUID order, String name) throws Exception {
        return mockMvc.perform(post("/api/payments/order/{id}/transfer/" + name, order)
                .header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private <T> java.util.List<T> race(java.util.concurrent.Callable<?> first, java.util.concurrent.Callable<?> second)
            throws Exception {
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        var start = new java.util.concurrent.CountDownLatch(1);
        try {
            var results = java.util.stream.Stream.of(first, second).map(task -> pool.submit(() -> {
                start.await();
                return task.call();
            })).toList();
            start.countDown();
            var values = new java.util.ArrayList<T>();
            for (var future : results) {
                @SuppressWarnings("unchecked")
                T value = (T) future.get(30, java.util.concurrent.TimeUnit.SECONDS);
                values.add(value);
            }
            return values;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void choosingTransfer_createsOnePayment_extendsTheDeadlineTo24Hours_andShowsTheData() throws Exception {
        String token = registerCustomer();
        UUID order = order(token, createVariant(5));
        assertThat(window(order)).isEqualTo(Duration.ofMinutes(60));

        pay(token, order, "TRANSFER").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
        PaymentEntity first = payment(order);
        pay(token, order, "TRANSFER").andExpect(status().isOk());
        // Cambiar de medio y volver no estira ni acorta el plazo.
        action(token, order, "cancel").andExpect(status().isOk());
        pay(token, order, "TRANSFER").andExpect(status().isOk());

        assertThat(payment(order).getId()).isEqualTo(first.getId());
        assertThat(window(order)).isEqualTo(Duration.ofHours(24));

        java.math.BigDecimal total = stored(order).getTotal();
        String body = instructions(token, order).andExpect(status().isOk())
                .andExpect(jsonPath("$.holder").value("Titular de Prueba"))
                .andExpect(jsonPath("$.bank").value("Banco de Prueba"))
                .andExpect(jsonPath("$.cbu").value("0000000000000000000000"))
                .andExpect(jsonPath("$.alias").value("prueba.alias"))
                .andReturn().getResponse().getContentAsString();

        assertThat(new java.math.BigDecimal(JsonPath.read(body, "$.amount").toString()))
                .isEqualByComparingTo(total);
        assertThat(JsonPath.<String>read(body, "$.whatsappUrl"))
                .startsWith("https://wa.me/5492235580912?text=")
                .contains(order.toString().substring(0, 8).toUpperCase())
                .doesNotContain("0000000000000000000000", "prueba.alias", "test.com");
    }

    @Test
    void afterTheDeadline_theOrderIsCancelled_stockReturnsOnce_andItCannotBeApproved() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(5);
        UUID order = order(token, variant);
        pay(token, order, "TRANSFER");
        LocalDateTime deadline = stored(order).getExpiresAt();

        assertThat(lifecycleService.expireIfDue(order, deadline.minusMinutes(1))).isFalse();
        assertThat(currentStock(variant)).isEqualTo(3);

        assertThat(lifecycleService.expireIfDue(order, deadline)).isTrue();
        assertThat(lifecycleService.expireIfDue(order, deadline.plusHours(1))).isFalse();

        assertThat(currentStock(variant)).isEqualTo(5);
        assertThat(stored(order).getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(payment(order).getPaymentStatus()).isEqualTo(PaymentStatus.REJECTED);
        assertThat(paymentService.approve(order)).isEqualTo(PaymentResolution.TOO_LATE);
        assertThat(stored(order).getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(currentStock(variant)).isEqualTo(5);
        pay(token, order, "TRANSFER").andExpect(status().isConflict());
        instructions(token, order).andExpect(status().isConflict());
    }

    @Test
    void anExpiredOrderNotYetCancelled_cannotBeExtendedNorApproved() throws Exception {
        String token = registerCustomer();
        UUID order = order(token, createVariant(5));
        pay(token, order, "TRANSFER");
        transaction().executeWithoutResult(s ->
                orderRepository.findByExternalId(order).orElseThrow().setExpiresAt(AppTime.now().minusMinutes(1)));

        pay(token, order, "TRANSFER").andExpect(status().isConflict());
        instructions(token, order).andExpect(status().isConflict());
        assertThat(paymentService.approve(order)).isEqualTo(PaymentResolution.TOO_LATE);
    }

    @Test
    void cancellingAPendingTransfer_returnsTheStockOnce() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(5);
        UUID order = order(token, variant);
        pay(token, order, "TRANSFER");

        cancel(token, order).andExpect(status().isNoContent());
        cancel(token, order).andExpect(status().is4xxClientError());

        assertThat(currentStock(variant)).isEqualTo(5);
        assertThat(payment(order).getPaymentStatus()).isEqualTo(PaymentStatus.REJECTED);
    }

    @Test
    void instructions_areOnlyForTheOwnerAndTheStaff() throws Exception {
        String owner = registerCustomer();
        UUID order = order(owner, createVariant(5));
        pay(owner, order, "TRANSFER");

        instructions(registerCustomer(), order).andExpect(status().isForbidden());
        instructions(adminToken(), order).andExpect(status().isOk());
        mockMvc.perform(get("/api/payments/order/{id}/transfer", order)).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ armado

    private UUID order(String token, ProductVariantEntity variant) throws Exception {
        mockMvc.perform(post("/api/carts/items")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productVariantId\": \"" + variant.getExternalId() + "\", \"quantity\": 2}"));
        return UUID.fromString(JsonPath.read(mockMvc.perform(post("/api/carts/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .param("deliveryType", "PICKUP"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.externalId"));
    }

    private ResultActions pay(String token, UUID order, String method) throws Exception {
        return mockMvc.perform(post("/api/payments/pay")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\": \"" + order + "\", \"paymentMethod\": \"" + method + "\"}"));
    }

    private ResultActions instructions(String token, UUID order) throws Exception {
        return mockMvc.perform(get("/api/payments/order/{id}/transfer", order)
                .header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private String employeeToken() throws Exception {
        String email = "empleado-" + shortId() + "@test.com";
        userService.create(UserRequestDTO.builder().birthDate(java.time.LocalDate.now().minusYears(30))
                .email(email).name("Empleado").lastName("Test").password(PASSWORD).role(Roles.ROLE_EMPLOYEE).build());
        return login(email, PASSWORD);
    }

    private ResultActions availability(String token) throws Exception {
        return mockMvc.perform(get("/api/transfer-settings/availability")
                .header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private ResultActions settings(String token) throws Exception {
        return mockMvc.perform(get("/api/transfer-settings").header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private ResultActions update(String token, String body) throws Exception {
        return mockMvc.perform(put("/api/transfer-settings")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions cancel(String token, UUID order) throws Exception {
        return mockMvc.perform(post("/api/orders/{id}/cancel", order).header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private OrderEntity stored(UUID order) {
        return transaction().execute(s -> orderRepository.findByExternalId(order).orElseThrow());
    }

    private PaymentEntity payment(UUID order) {
        return paymentRepository.findByOrder_ExternalId(order).orElseThrow();
    }

    private Duration window(UUID order) {
        OrderEntity stored = stored(order);
        return Duration.between(stored.getCreatedAt(), stored.getExpiresAt());
    }
}
