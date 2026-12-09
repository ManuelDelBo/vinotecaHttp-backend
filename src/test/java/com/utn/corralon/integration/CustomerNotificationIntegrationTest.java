package com.utn.corralon.integration;

import static org.mockito.Mockito.times;
import com.utn.corralon.features.payment.entity.PaymentResolution;
import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.config.AppTime;
import com.utn.corralon.features.auth.CredentialsRepository;
import com.utn.corralon.features.auth.PasswordResetTokenService;
import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.order.repository.OrderRepository;
import com.utn.corralon.features.order.service.IOrderLifecycleService;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.user.dto.UserRequestDTO;
import com.utn.corralon.features.user.service.IUserService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@TestPropertySource(properties = "app.password-recovery.enabled=true")
class CustomerNotificationIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired private OrderRepository orderRepository;
    @Autowired private com.utn.corralon.features.payment.service.IPaymentService paymentService;
    @Autowired private IUserService userService;
    @Autowired private IOrderLifecycleService lifecycle;
    @Autowired private PasswordResetTokenService resetTokens;
    @Autowired private CredentialsRepository credentials;
    @Autowired private com.utn.corralon.features.notifications.repository.NotificationRepository notifications;
    @MockitoSpyBean private com.utn.corralon.features.user.repository.UserRepository users;

    @Test
    void theWelcomeArrivesWhenTheAccountIsActivated_onlyOnce() throws Exception {
        String email = email();
        registerPendingCustomer(email);
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(emailService, atLeastOnce()).sendEmailVerificationEmail(eq(email), any(), link.capture());
        String token = URLDecoder.decode(link.getValue().substring(link.getValue().indexOf("token=") + 6),
                StandardCharsets.UTF_8);

        verifyEmail(token).andExpect(status().is2xxSuccessful());
        verifyEmail(token);

        List<Map<String, Object>> mine = mine(login(email, PASSWORD));
        assertThat(mine).extracting(n -> n.get("type")).containsExactly("USER_REGISTRATION");
        assertThat(mine.get(0)).containsEntry("title", "¡Bienvenido a nuestra vinoteca!").containsEntry("read", false);
    }

    @Test
    void passwordNoticesComeFromCompletedChanges_notFromRequests() throws Exception {
        String email = email();
        String session = registerCustomer(email);

        json(post("/api/auth/forgot-password"), null, "{\"email\": \"" + email + "\"}").andExpect(status().isOk());
        assertThat(mine(session)).isEmpty();

        String reset = resetTokens.issue(email, credentials.findByUsername(email).orElseThrow().getPassword());
        json(post("/api/auth/reset-password"), null,
                "{\"token\": \"" + reset + "\", \"newPassword\": \"otra-clave-segura-8\"}").andExpect(status().isOk());
        String afterReset = login(email, "otra-clave-segura-8");
        assertThat(mine(afterReset)).extracting(n -> n.get("type")).containsExactly("PASSWORD_CHANGED");

        json(put("/api/users/me/password"), afterReset,
                "{\"currentPassword\": \"otra-clave-segura-8\", \"newPassword\": \"tercera-clave-segura-9\"}")
                .andExpect(status().is2xxSuccessful());
        List<Map<String, Object>> mine = mine(login(email, "tercera-clave-segura-9"));
        assertThat(mine).extracting(n -> n.get("type")).containsExactly("PASSWORD_CHANGED", "PASSWORD_CHANGED");
        assertThat(mine.toString()).doesNotContain("clave-segura", reset);
    }

    @Test
    void anOrderPaidByTransfer_notifiesEachRealStepOnce() throws Exception {
        String customer = registerCustomer(email());
        String admin = staff(Roles.ROLE_ADMIN);
        UUID order = order(customer, createVariant(5));
        assertThat(types(customer, order)).containsExactly("ORDER_CREATED");

        pay(customer, order);
        parallel(() -> declare(customer, order), () -> declare(customer, order));
        declare(customer, order);
        assertThat(types(customer, order)).containsExactly("TRANSFER_DECLARED", "ORDER_CREATED");

        parallel(() -> confirm(admin, order), () -> confirm(admin, order));
        confirm(admin, order);
        assertThat(types(customer, order)).containsExactly("PURCHASE_CONFIRMED", "TRANSFER_DECLARED", "ORDER_CREATED");
        assertThat(mine(customer).get(0))
                .containsEntry("title", "¡Tu compra fue confirmada!")
                .containsEntry("message", "Tu pago del pedido #" + order.toString().substring(0, 8).toUpperCase()
                        + " fue aprobado correctamente. ¡Gracias por tu compra!");
        // El correo de la compra sigue saliendo una sola vez.
        verify(emailService, times(1)).sendPurchaseConfirmationEmail(
                eq(users.findByExternalId(orderOwner(order)).orElseThrow().getEmail()), any(), any(), any());
    }

    @Test
    void eachRejectionIsItsOwnNotice_andNeverConfirmsThePurchase() throws Exception {
        String customer = registerCustomer(email());
        String employee = staff(Roles.ROLE_EMPLOYEE);
        UUID order = order(customer, createVariant(5));

        for (int attempt = 1; attempt <= 2; attempt++) {
            pay(customer, order);
            declare(customer, order);
            reject(employee, order, "Importe incorrecto " + attempt);
            reject(employee, order, "Importe incorrecto " + attempt);
        }

        assertThat(types(customer, order)).containsExactly(
                "PAYMENT_REJECTED", "TRANSFER_DECLARED", "PAYMENT_REJECTED", "TRANSFER_DECLARED", "ORDER_CREATED");
        assertThat((String) mine(customer).get(0).get("message"))
                .contains("Importe incorrecto 2", "elegir nuevamente");
    }

    @Test
    void cancellationAndExpiryNotifyOnce_withoutInternalNotes() throws Exception {
        String customer = registerCustomer(email());
        String admin = staff(Roles.ROLE_ADMIN);
        UUID cancelled = order(customer, createVariant(5));
        pay(customer, cancelled);
        declare(customer, cancelled);
        UUID expired = order(customer, createVariant(5));

        String note = "{\"reason\": \"nota interna reservada\"}";
        parallel(() -> json(post("/api/orders/{id}/cancel", cancelled), admin, note),
                () -> json(post("/api/orders/{id}/cancel", cancelled), admin, note));
        transaction().executeWithoutResult(s -> orderRepository.findByExternalId(expired).orElseThrow()
                .setExpiresAt(AppTime.now().minusMinutes(5)));
        assertThat(lifecycle.expireIfDue(expired, AppTime.now())).isTrue();
        assertThat(lifecycle.expireIfDue(expired, AppTime.now())).isFalse();

        confirm(admin, cancelled).andExpect(status().isConflict());
        confirm(admin, expired).andExpect(status().isNotFound()); // vencio sin medio de pago
        assertThat(paymentService.approve(cancelled)).isEqualTo(PaymentResolution.TOO_LATE);

        assertThat(types(customer, cancelled)).containsExactly("ORDER_CANCELLED", "TRANSFER_DECLARED", "ORDER_CREATED");
        assertThat(types(customer, expired)).containsExactly("ORDER_EXPIRED", "ORDER_CREATED");
        assertThat(mine(customer).toString()).doesNotContain("nota interna reservada").contains("La tienda canceló");
    }

    @Test
    void aCheckoutRetriedWithTheSameKey_notifiesOnce() throws Exception {
        String customer = registerCustomer(email());
        ProductVariantEntity variant = createVariant(5);
        String key = UUID.randomUUID().toString();
        addToCart(customer, variant);

        UUID first = checkout(customer, key);
        UUID second = checkout(customer, key);

        assertThat(second).isEqualTo(first);
        assertThat(types(customer, first)).containsExactly("ORDER_CREATED");
    }

    @Test
    void anAlreadyPaidPurchaseWithoutNotice_neverGetsOneAfterwards() throws Exception {
        String customer = registerCustomer(email());
        String admin = staff(Roles.ROLE_ADMIN);
        UUID order = order(customer, createVariant(5));
        pay(customer, order);
        declare(customer, order);
        confirm(admin, order).andExpect(status().isOk());
        // Como una compra anterior a esta etapa: pagada y sin ningun aviso.
        UUID owner = orderOwner(order);
        transaction().executeWithoutResult(s -> notifications.deleteAllByUser_ExternalId(owner));

        assertThat(paymentService.approve(order)).isEqualTo(PaymentResolution.ALREADY_APPLIED);
        confirm(admin, order).andExpect(status().isConflict());
        declare(customer, order);

        assertThat(mine(customer)).isEmpty();
    }

    @Test
    void aFailureWritingTheNotice_leavesThePurchaseAndThePaymentIntact() throws Exception {
        String customer = registerCustomer(email());
        String admin = staff(Roles.ROLE_ADMIN);
        doThrow(new IllegalStateException("sin avisos")).when(users).isVerifiedWithRole(any(), any());
        try {
            UUID order = order(customer, createVariant(5));
            pay(customer, order);
            declare(customer, order).andExpect(status().isOk());
            confirm(admin, order).andExpect(status().isOk());

            String state = transaction().execute(s -> orderRepository.findByExternalId(order).orElseThrow().getStatus().name());
            assertThat(state).isEqualTo("PAID");
            assertThat(types(customer, order)).isEmpty();
        } finally {
            reset(users);
        }
    }

    @Test
    void everyoneSeesAndMarksOnlyTheirOwn_andStaffNoticesStayInternal() throws Exception {
        String ana = registerCustomer(email());
        String beto = registerCustomer(email());
        String admin = staff(Roles.ROLE_ADMIN);
        String employee = staff(Roles.ROLE_EMPLOYEE);
        UUID order = order(ana, createVariant(5));
        pay(ana, order);
        declare(ana, order);
        confirm(admin, order).andExpect(status().isOk());

        assertThat(mine(beto)).isEmpty();
        assertThat(mine(ana)).extracting(n -> n.get("type")).doesNotContain("ORDER_CONFIRMED");
        json(get("/api/payment-management/bell"), ana, null).andExpect(status().isForbidden());
        json(get("/api/notifications/mine"), null, null).andExpect(status().isUnauthorized());
        json(get("/api/notifications/mine"), admin, null).andExpect(status().isForbidden());
        json(get("/api/notifications/mine"), employee, null).andExpect(status().isForbidden());

        String id = (String) mine(ana).get(0).get("id");
        json(patch("/api/notifications/{id}/read", id), beto, null).andExpect(status().is4xxClientError());
        json(delete("/api/notifications/{id}", id), beto, null).andExpect(status().isForbidden());
        json(delete("/api/notifications/{id}", id), ana, null).andExpect(status().isForbidden());
        json(post("/api/notifications"), ana, "{}").andExpect(status().is4xxClientError());
        json(patch("/api/notifications/mine/read-all"), beto, null).andExpect(status().isNoContent());
        assertThat(unread(ana)).isEqualTo(3);

        json(patch("/api/notifications/{id}/read", id), ana, null).andExpect(status().isOk());
        assertThat(unread(ana)).isEqualTo(2);
        json(patch("/api/notifications/mine/read-all"), ana, null).andExpect(status().isNoContent());
        assertThat(unread(ana)).isZero();
        assertThat(mine(ana)).hasSize(3);

        // La campanita del personal sigue igual: su aviso de compra continua sin leer.
        String bell = body(json(get("/api/payment-management/bell"), employee, null));
        assertThat(JsonPath.<List<Boolean>>read(bell, "$.purchases[?(@.orderId == '" + order + "')].read"))
                .containsExactly(false);
    }

    @Test
    void staffAccountsAndTheirPasswordChanges_generateNoCustomerNotices() throws Exception {
        String email = account(Roles.ROLE_EMPLOYEE);
        json(put("/api/users/me/password"), login(email, PASSWORD),
                "{\"currentPassword\": \"" + PASSWORD + "\", \"newPassword\": \"otra-clave-segura-8\"}")
                .andExpect(status().is2xxSuccessful());

        assertThat(notifications.existsByUser_ExternalId(users.findByEmail(email).orElseThrow().getExternalId()))
                .isFalse();
    }

    // ------------------------------------------------------------ ayudas

    private UUID orderOwner(UUID order) {
        return transaction().execute(s -> orderRepository.findByExternalId(order).orElseThrow().getUser().getExternalId());
    }

    private static String email() {
        return "aviso-" + UUID.randomUUID().toString().substring(0, 10) + "@test.com";
    }

    private String account(Roles role) {
        String email = email();
        userService.create(UserRequestDTO.builder().birthDate(LocalDate.now().minusYears(30))
                .email(email).name("Cuenta").lastName("Test").password(PASSWORD).role(role).build());
        return email;
    }

    private String staff(Roles role) throws Exception {
        return login(account(role), PASSWORD);
    }

    private ResultActions json(MockHttpServletRequestBuilder request, String token, String body) throws Exception {
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, bearer(token));
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body.getBytes(StandardCharsets.UTF_8));
        }
        return mockMvc.perform(request);
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private ResultActions verifyEmail(String token) throws Exception {
        return json(post("/api/auth/verify-email"), null, "{\"token\": \"" + token + "\"}");
    }

    private List<Map<String, Object>> mine(String token) throws Exception {
        return JsonPath.read(body(json(get("/api/notifications/mine?size=50"), token, null).andExpect(status().isOk())),
                "$.content");
    }

    private int unread(String token) throws Exception {
        return JsonPath.read(body(json(get("/api/notifications/mine"), token, null)), "$.unreadCount");
    }

    private List<Object> types(String token, UUID order) throws Exception {
        return mine(token).stream().filter(n -> order.toString().equals(n.get("orderId")))
                .map(n -> n.get("type")).toList();
    }

    private void addToCart(String token, ProductVariantEntity variant) throws Exception {
        json(post("/api/carts/items"), token,
                "{\"productVariantId\": \"" + variant.getExternalId() + "\", \"quantity\": 1}");
    }

    private UUID checkout(String token, String key) throws Exception {
        return UUID.fromString(JsonPath.read(body(mockMvc.perform(post("/api/carts/checkout")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .header("Idempotency-Key", key)
                .param("deliveryType", "PICKUP"))), "$.externalId"));
    }

    private UUID order(String token, ProductVariantEntity variant) throws Exception {
        addToCart(token, variant);
        return checkout(token, UUID.randomUUID().toString());
    }

    private void pay(String token, UUID order) throws Exception {
        json(post("/api/payments/pay"), token, "{\"orderId\": \"" + order + "\", \"paymentMethod\": \"TRANSFER\"}")
                .andExpect(status().isOk());
    }

    private ResultActions declare(String token, UUID order) throws Exception {
        return json(post("/api/payments/order/{id}/transfer/declare", order), token, null);
    }

    private ResultActions confirm(String token, UUID order) throws Exception {
        return json(post("/api/payment-management/orders/{id}/confirm", order), token, null);
    }

    private ResultActions reject(String token, UUID order, String reason) throws Exception {
        return json(post("/api/payment-management/orders/{id}/reject", order), token, "{\"reason\": \"" + reason + "\"}");
    }

    private interface Action {
        ResultActions run() throws Exception;
    }

    private void parallel(Action first, Action second) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            var futures = List.of(first, second).stream().map(action -> pool.submit(() -> {
                start.await();
                return action.run();
            })).toList();
            start.countDown();
            for (var future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
