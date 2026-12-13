package com.utn.vinoteca.integration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.hamcrest.Matchers.contains;
import com.jayway.jsonpath.JsonPath;
import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.features.auth.Roles;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.service.IOrderLifecycleService;
import com.utn.vinoteca.features.payment.entity.PaymentEntity;
import com.utn.vinoteca.features.payment.entity.PaymentStatus;
import com.utn.vinoteca.features.payment.repository.PaymentRepository;
import com.utn.vinoteca.features.payment.repository.PaymentReviewRepository;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.features.user.dto.UserRequestDTO;
import com.utn.vinoteca.features.user.service.IUserService;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PaymentManagementIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired private com.utn.vinoteca.features.order.repository.OrderRepository orderRepository;
    @Autowired private IUserService userService;
    @Autowired private com.utn.vinoteca.features.order.service.IOrderService orderService;
    @Autowired private PaymentRepository payments;
    @Autowired private PaymentReviewRepository reviews;
    @Autowired private IOrderLifecycleService lifecycle;

    @Test
    void onlyAuthorizedStaffReachesTheBellAndTheReview() throws Exception {
        String customer = registerCustomer();
        UUID order = declared(customer, createVariant(5));

        for (String path : List.of("/bell", "/pending", "/history", "/orders/" + order)) {
            read(customer, path).andExpect(status().isForbidden());
            mockMvc.perform(get("/api/payment-management" + path)).andExpect(status().isUnauthorized());
        }
        send(customer, "/orders/" + order + "/confirm", null).andExpect(status().isForbidden());
        send(customer, "/orders/" + order + "/reject", "{\"reason\":\"x\"}").andExpect(status().isForbidden());
        send(customer, "/bell/read-all", null).andExpect(status().isForbidden());
        assertThat(statusOf(order)).isEqualTo(OrderStatus.PENDING_PAYMENT);

        String employee = staff(Roles.ROLE_EMPLOYEE);
        read(employee, "/bell").andExpect(status().isOk());
        read(employee, "/pending").andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.orderId == '" + order + "')]", hasSize(1)));
        read(employee, "/orders/" + order).andExpect(status().isOk()).andExpect(jsonPath("$.resolvable").value(true));
    }

    @Test
    void confirming_paysTheOrder_recordsWho_andNotifiesEachStaffMemberOnce() throws Exception {
        String customer = registerCustomer();
        String employee = staff(Roles.ROLE_EMPLOYEE);
        String admin = staff(Roles.ROLE_ADMIN);
        UUID order = declared(customer, createVariant(5));
        long pendingBefore = pendingCount(employee);

        send(employee, "/orders/" + order + "/confirm", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("APPROVED"))
                .andExpect(jsonPath("$.reviews[0].decision").value("CONFIRMED"))
                .andExpect(jsonPath("$.reviews[0].reviewer").value("Personal Test"))
                .andExpect(jsonPath("$.reviews[0].reviewedAt").isNotEmpty());
        send(admin, "/orders/" + order + "/confirm", null).andExpect(status().isConflict());
        send(admin, "/orders/" + order + "/reject", "{\"reason\":\"tarde\"}").andExpect(status().isConflict());

        assertThat(statusOf(order)).isEqualTo(OrderStatus.PAID);
        assertThat(reviews.findByPaymentIdOrderByIdDesc(payment(order).getId())).hasSize(1);
        assertThat(pendingCount(employee)).isEqualTo(pendingBefore - 1);
        for (String token : List.of(employee, admin)) {
            read(token, "/bell")
                    .andExpect(jsonPath("$.purchases[?(@.orderId == '" + order + "')]", hasSize(1)))
                    .andExpect(jsonPath("$.unreadCount").value(1));
        }

        // Marcar leida es de cada uno y no borra el historial.
        String id = JsonPath.read(body(read(employee, "/bell")), "$.purchases[0].notificationId");
        send(admin, "/bell/" + id + "/read", null).andExpect(status().isNotFound());
        send(employee, "/bell/" + id + "/read", null).andExpect(status().isNoContent());
        read(employee, "/bell").andExpect(jsonPath("$.unreadCount").value(0))
                .andExpect(jsonPath("$.purchases[0].read").value(true));
        read(admin, "/bell").andExpect(jsonPath("$.unreadCount").value(1));
        send(admin, "/bell/read-all", null).andExpect(status().isNoContent());
        read(admin, "/bell").andExpect(jsonPath("$.unreadCount").value(0))
                .andExpect(jsonPath("$.purchases[0].orderId").value(order.toString()));

        read(employee, "/history?state=APPROVED")
                .andExpect(jsonPath("$.content[?(@.orderId == '" + order + "')]", hasSize(1)));
    }

    @Test
    void rejecting_needsAReason_keepsOrderAndStock_andLetsTheCustomerTryAgain() throws Exception {
        String customer = registerCustomer();
        String employee = staff(Roles.ROLE_EMPLOYEE);
        ProductVariantEntity variant = createVariant(5);
        UUID order = declared(customer, variant);

        send(employee, "/orders/" + order + "/reject", "{\"reason\":\"   \"}").andExpect(status().isBadRequest());
        send(employee, "/orders/" + order + "/reject", "{\"reason\":\"No llegó el dinero\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("REJECTED"))
                .andExpect(jsonPath("$.reviews[0].reason").value("No llegó el dinero"))
                .andExpect(jsonPath("$.reviews[0].declaredAt").isNotEmpty());

        assertThat(statusOf(order)).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(currentStock(variant)).isEqualTo(3);
        mockMvc.perform(get("/api/payments/order/{id}", order).header(HttpHeaders.AUTHORIZATION, bearer(customer)))
                .andExpect(jsonPath("$.rejectionReason").value("No llegó el dinero"));
        read(employee, "/history?state=REJECTED")
                .andExpect(jsonPath("$.content[?(@.orderId == '" + order + "')]", hasSize(1)));

        pay(customer, order);
        assertThat(payment(order).getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void aTransferDeclaredInTime_canBeConfirmedAfterTheDeadline() throws Exception {
        String customer = registerCustomer();
        String employee = staff(Roles.ROLE_EMPLOYEE);
        UUID order = declared(customer, createVariant(5));
        expire(order);

        assertThat(lifecycle.expireIfDue(order, LocalDateTime.now().plusDays(3))).isFalse();
        send(employee, "/orders/" + order + "/confirm", null).andExpect(status().isOk());
        assertThat(statusOf(order)).isEqualTo(OrderStatus.PAID);
    }

    @Test
    void rejectedAfterTheDeadline_theOrderThenExpires_andReleasesStock() throws Exception {
        String customer = registerCustomer();
        String employee = staff(Roles.ROLE_EMPLOYEE);
        ProductVariantEntity variant = createVariant(5);
        UUID order = declared(customer, variant);
        expire(order);

        send(employee, "/orders/" + order + "/reject", "{\"reason\":\"Comprobante invalido\"}")
                .andExpect(status().isOk());
        assertThat(lifecycle.expireIfDue(order, AppTime.now().plusMinutes(1))).isTrue();
        assertThat(currentStock(variant)).isEqualTo(5);
        assertThat(lifecycle.expireIfDue(order, AppTime.now().plusDays(1))).isFalse();
        assertThat(currentStock(variant)).isEqualTo(5);
        read(employee, "/history?state=EXPIRED")
                .andExpect(jsonPath("$.content[?(@.orderId == '" + order + "')]", hasSize(1)));
    }

    @Test
    void expiredOrCancelledOrders_cannotBeResolved() throws Exception {
        String customer = registerCustomer();
        String employee = staff(Roles.ROLE_EMPLOYEE);
        UUID late = order(customer, createVariant(5));
        pay(customer, late);
        expire(late);
        UUID cancelled = declared(customer, createVariant(5));
        cancel(employee, cancelled, "No corresponde").andExpect(status().isNoContent());

        for (UUID order : List.of(late, cancelled)) {
            send(employee, "/orders/" + order + "/confirm", null).andExpect(status().isConflict());
            // Solo queda la cancelacion del personal: ninguna confirmacion.
            assertThat(reviews.findByPaymentIdOrderByIdDesc(payment(order).getId()))
                    .hasSize(order.equals(cancelled) ? 1 : 0);
        }
    }

    @Test
    void cancellingWhileTheTransferIsBeingDeclared_doesNotCancelTheOrder() throws Exception {
        String email = "cliente-" + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
        String customer = registerCustomer(email);
        ProductVariantEntity variant = createVariant(5);
        UUID order = order(customer, variant);
        pay(customer, order);

        var pool = Executors.newSingleThreadExecutor();
        try {
            // El aviso tiene el pedido bloqueado cuando llega la cancelacion del cliente.
            var cancellation = transaction().execute(s -> {
                orderRepository.findByExternalIdForUpdate(order).orElseThrow();
                payment(order).setTransferDeclaredAt(AppTime.now());
                payments.flush();
                var future = pool.submit(() -> orderService.cancelOrder(order, email));
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                return future;
            });

            org.assertj.core.api.Assertions.assertThatThrownBy(() -> cancellation.get(30, TimeUnit.SECONDS))
                    .hasMessageContaining("comunicate con la vinoteca");
        } finally {
            pool.shutdownNow();
        }

        assertThat(statusOf(order)).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(currentStock(variant)).isEqualTo(3);
    }

    @Test
    void anOverdueTransferUnderReview_isStillListedAmongTheCustomersPendingOrders() throws Exception {
        String customer = registerCustomer();
        UUID order = declared(customer, createVariant(5));
        expire(order);

        mockMvc.perform(get("/api/orders/user/pending").header(HttpHeaders.AUTHORIZATION, bearer(customer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.externalId == '" + order + "')]", hasSize(1)));
    }

    @Test
    void theExistingNotificationEndpointsKeepWorking() throws Exception {
        String admin = staff(Roles.ROLE_ADMIN);
        String customer = registerCustomer();
        UUID order = declared(customer, createVariant(5));
        send(admin, "/orders/" + order + "/confirm", null).andExpect(status().isOk());
        String userId = transaction().execute(s -> orderRepository.findByExternalId(order).orElseThrow()
                .getUser().getExternalId().toString());

        mockMvc.perform(post("/api/notifications").header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + userId + "\",\"message\":\"hola\",\"type\":\"NEW_PROMOTION\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(get("/api/notifications/user/{id}", userId).header(HttpHeaders.AUTHORIZATION, bearer(customer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.type == 'NEW_PROMOTION')]", hasSize(1)))
                .andExpect(jsonPath("$[?(@.type == 'ORDER_CONFIRMED')]", hasSize(0)));
    }

    @Test
    void staffCancellingADeclaredTransfer_isRecordedOnceWithWhoWhenAndWhy() throws Exception {
        for (Roles role : new Roles[]{Roles.ROLE_EMPLOYEE, Roles.ROLE_ADMIN}) {
            String staff = staff(role);
            ProductVariantEntity variant = createVariant(5);
            UUID order = declared(registerCustomer(), variant);

            // Sin motivo no cambia nada.
            cancel(staff, order, null).andExpect(status().is4xxClientError());
            assertThat(statusOf(order)).isEqualTo(OrderStatus.PENDING_PAYMENT);
            assertThat(currentStock(variant)).isEqualTo(3);

            cancel(staff, order, "No llegó el dinero").andExpect(status().isNoContent());
            cancel(staff, order, "No llegó el dinero").andExpect(status().is4xxClientError());

            assertThat(currentStock(variant)).isEqualTo(5);
            read(staff, "/orders/" + order)
                    .andExpect(jsonPath("$.state").value("CANCELLED"))
                    .andExpect(jsonPath("$.reviews", hasSize(1)))
                    .andExpect(jsonPath("$.reviews[0].decision").value("CANCELLED"))
                    .andExpect(jsonPath("$.reviews[0].reason").value("No llegó el dinero"))
                    .andExpect(jsonPath("$.reviews[0].reviewer").value("Personal Test"))
                    .andExpect(jsonPath("$.reviews[0].reviewedAt").isNotEmpty())
                    .andExpect(jsonPath("$.reviews[0].declaredAt").isNotEmpty());
        }
    }

    @RepeatedTest(6)
    void aCancellationRacingAnotherResolution_leavesASingleRecord(org.junit.jupiter.api.RepetitionInfo repetition)
            throws Exception {
        String admin = staff(Roles.ROLE_ADMIN);
        ProductVariantEntity variant = createVariant(5);
        UUID order = declared(registerCustomer(), variant);

        var pool = Executors.newFixedThreadPool(2);
        var start = new java.util.concurrent.CountDownLatch(1);
        try {
            var cancellation = pool.submit(() -> {
                start.await();
                return cancel(admin, order, "Cancelada").andReturn().getResponse().getStatus();
            });
            var other = pool.submit(() -> {
                start.await();
                // Alterna: contra otra cancelacion y contra una confirmacion.
                return repetition.getCurrentRepetition() % 2 == 0
                        ? cancel(admin, order, "Cancelada").andReturn().getResponse().getStatus()
                        : send(admin, "/orders/" + order + "/confirm", null).andReturn().getResponse().getStatus();
            });
            start.countDown();
            var results = java.util.List.of(cancellation.get(30, TimeUnit.SECONDS), other.get(30, TimeUnit.SECONDS));
            assertThat(results.stream().filter(code -> code < 300).count()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        read(admin, "/orders/" + order).andExpect(jsonPath("$.reviews", hasSize(1)));
        assertThat(currentStock(variant)).isEqualTo(statusOf(order) == OrderStatus.CANCELLED ? 5 : 3);
    }

    @Test
    void aRejectionStaysInTheEventHistory_afterApprovalOrCancellation() throws Exception {
        String admin = staff(Roles.ROLE_ADMIN);
        String customer = registerCustomer();
        UUID approved = declared(customer, createVariant(5));
        UUID cancelled = declared(registerCustomer(), createVariant(5));
        for (UUID order : new UUID[]{approved, cancelled}) {
            send(admin, "/orders/" + order + "/reject", "{\"reason\":\"Importe incorrecto\"}").andExpect(status().isOk());
        }
        pay(customer, approved);
        mockMvc.perform(post("/api/payments/order/{id}/transfer/declare", approved)
                .header(HttpHeaders.AUTHORIZATION, bearer(customer))).andExpect(status().isOk());
        send(admin, "/orders/" + approved + "/confirm", null).andExpect(status().isOk());
        cancel(admin, cancelled, null).andExpect(status().isNoContent());

        read(admin, "/orders/" + approved).andExpect(jsonPath("$.state").value("APPROVED"))
                .andExpect(jsonPath("$.reviews[*].decision").value(contains("CONFIRMED", "REJECTED")));
        read(admin, "/orders/" + cancelled).andExpect(jsonPath("$.state").value("CANCELLED"))
                .andExpect(jsonPath("$.reviews[*].decision").value(contains("CANCELLED", "REJECTED")));

        String rejections = body(read(admin, "/events?decision=REJECTED&size=50").andExpect(status().isOk()));
        for (UUID order : new UUID[]{approved, cancelled}) {
            java.util.List<java.util.Map<String, Object>> events =
                    JsonPath.read(rejections, "$.content[?(@.orderId == '" + order + "')]");
            assertThat(events).hasSize(1);
            assertThat(events.get(0)).containsEntry("reason", "Importe incorrecto").containsEntry("reviewer", "Personal Test")
                    .containsEntry("currentState", order.equals(approved) ? "APPROVED" : "CANCELLED");
            assertThat(events.get(0).get("reviewedAt")).isNotNull();
        }
    }

    @Test
    void notificationsAreOnlyTouchedByTheirOwner_andPurchaseNoticesAreKept() throws Exception {
        String admin = staff(Roles.ROLE_ADMIN);
        String otherAdmin = staff(Roles.ROLE_ADMIN);
        String employee = staff(Roles.ROLE_EMPLOYEE);
        String customer = registerCustomer();
        UUID order = declared(customer, createVariant(5));
        send(admin, "/orders/" + order + "/confirm", null).andExpect(status().isOk());
        String notice = "$.purchases[?(@.orderId == '" + order + "')]";
        String mine = JsonPath.<java.util.List<String>>read(body(read(admin, "/bell")), notice + ".notificationId").get(0);

        for (String intruder : new String[]{otherAdmin, employee, customer}) {
            mockMvc.perform(delete("/api/notifications/{id}", mine).header(HttpHeaders.AUTHORIZATION, bearer(intruder)))
                    .andExpect(status().is4xxClientError());
        }
        mockMvc.perform(patch("/api/notifications/{id}/read", mine).header(HttpHeaders.AUTHORIZATION, bearer(customer)))
                .andExpect(status().is4xxClientError());
        send(otherAdmin, "/bell/" + mine + "/read", null).andExpect(status().is4xxClientError());
        read(customer, "/bell").andExpect(status().isForbidden());
        read(customer, "/events").andExpect(status().isForbidden());
        // Ni siquiera su duenio puede borrar un aviso de compra.
        mockMvc.perform(delete("/api/notifications/{id}", mine).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().is4xxClientError());

        send(admin, "/bell/" + mine + "/read", null).andExpect(status().is2xxSuccessful());
        assertThat(JsonPath.<java.util.List<Boolean>>read(body(read(admin, "/bell")), notice + ".read"))
                .containsExactly(true);
        assertThat(JsonPath.<java.util.List<Boolean>>read(body(read(otherAdmin, "/bell")), notice + ".read"))
                .containsExactly(false);
    }

    @RepeatedTest(6)
    void twoPeopleResolvingAtOnce_onlyOneWins() throws Exception {
        String customer = registerCustomer();
        String employee = staff(Roles.ROLE_EMPLOYEE);
        String admin = staff(Roles.ROLE_ADMIN);
        UUID order = declared(customer, createVariant(5));

        List<Integer> statuses = race(
                () -> send(employee, "/orders/" + order + "/confirm", null).andReturn().getResponse().getStatus(),
                () -> send(admin, "/orders/" + order + "/reject", "{\"reason\":\"no\"}")
                        .andReturn().getResponse().getStatus());

        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        assertThat(reviews.findByPaymentIdOrderByIdDesc(payment(order).getId())).hasSize(1);
        assertThat(statusOf(order) == OrderStatus.PAID)
                .isEqualTo(payment(order).getPaymentStatus() == PaymentStatus.APPROVED);
    }

    @RepeatedTest(6)
    void doubleConfirmation_notifiesOnce() throws Exception {
        String customer = registerCustomer();
        String employee = staff(Roles.ROLE_EMPLOYEE);
        UUID order = declared(customer, createVariant(5));
        Callable<Integer> confirm = () -> send(employee, "/orders/" + order + "/confirm", null)
                .andReturn().getResponse().getStatus();

        assertThat(race(confirm, confirm)).containsExactlyInAnyOrder(200, 409);
        read(employee, "/bell")
                .andExpect(jsonPath("$.purchases[?(@.orderId == '" + order + "')]", hasSize(1)));
    }

    private List<Integer> race(Callable<Integer> first, Callable<Integer> second) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            var futures = List.of(first, second).stream().map(task -> pool.submit(() -> {
                start.await();
                return task.call();
            })).toList();
            start.countDown();
            return List.of(futures.get(0).get(30, TimeUnit.SECONDS), futures.get(1).get(30, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private void expire(UUID order) {
        transaction().executeWithoutResult(s -> orderRepository.findByExternalId(order).orElseThrow()
                .setExpiresAt(AppTime.now().minusMinutes(5)));
    }

    private UUID declared(String customer, ProductVariantEntity variant) throws Exception {
        UUID order = order(customer, variant);
        pay(customer, order);
        mockMvc.perform(post("/api/payments/order/{id}/transfer/declare", order)
                .header(HttpHeaders.AUTHORIZATION, bearer(customer))).andExpect(status().isOk());
        return order;
    }

    private UUID order(String token, ProductVariantEntity variant) throws Exception {
        mockMvc.perform(post("/api/carts/items").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productVariantId\": \"" + variant.getExternalId() + "\", \"quantity\": 2}"));
        return UUID.fromString(JsonPath.read(body(mockMvc.perform(post("/api/carts/checkout")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .param("deliveryType", "PICKUP"))), "$.externalId"));
    }

    private void pay(String token, UUID order) throws Exception {
        mockMvc.perform(post("/api/payments/pay").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\": \"" + order + "\", \"paymentMethod\": \"TRANSFER\"}"))
                .andExpect(status().isOk());
    }

    private String staff(Roles role) throws Exception {
        String email = "personal-" + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
        userService.create(UserRequestDTO.builder().birthDate(LocalDate.now().minusYears(30))
                .email(email).name("Personal").lastName("Test").password(PASSWORD).role(role).build());
        return login(email, PASSWORD);
    }

    private ResultActions read(String token, String path) throws Exception {
        return mockMvc.perform(get("/api/payment-management" + path).header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private ResultActions send(String token, String path, String json) throws Exception {
        var request = post("/api/payment-management" + path).header(HttpHeaders.AUTHORIZATION, bearer(token));
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.getBytes(StandardCharsets.UTF_8));
        }
        return mockMvc.perform(request);
    }

    private ResultActions cancel(String token, UUID order, String reason) throws Exception {
        var request = post("/api/orders/{id}/cancel", order).header(HttpHeaders.AUTHORIZATION, bearer(token));
        if (reason != null) {
            request.contentType(MediaType.APPLICATION_JSON)
                    .content(("{\"reason\":\"" + reason + "\"}").getBytes(StandardCharsets.UTF_8));
        }
        return mockMvc.perform(request);
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private long pendingCount(String token) throws Exception {
        return ((Number) JsonPath.read(body(read(token, "/bell")), "$.pendingCount")).longValue();
    }

    private PaymentEntity payment(UUID order) {
        return payments.findByOrder_ExternalId(order).orElseThrow();
    }

    private OrderStatus statusOf(UUID order) {
        return transaction().execute(s -> orderRepository.findByExternalId(order).orElseThrow().getStatus());
    }
}
