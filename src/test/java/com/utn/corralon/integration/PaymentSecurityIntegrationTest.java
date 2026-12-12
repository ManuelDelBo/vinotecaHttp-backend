package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.order.enums.OrderStatus;
import com.utn.corralon.features.order.repository.OrderRepository;
import com.utn.corralon.features.payment.entity.PaymentStatus;
import com.utn.corralon.features.payment.repository.PaymentRepository;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.user.dto.UserRequestDTO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Etapa 0 de pagos: nadie se marca pagado solo y cada uno accede unicamente a lo suyo. */
class PaymentSecurityIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Test
    void choosingAPaymentMethod_neverMarksTheOrderAsPaid() throws Exception {
        String token = registerCustomer();
        String orderId = order(token);

        for (String method : List.of("TRANSFER", "TRANSFER")) {
            pay(token, orderId, method).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
        }
        pay(token, orderId, "MERCADO_PAGO").andExpect(status().isConflict());

        assertThat(statusOf(orderId)).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(paymentRepository.findByOrder_ExternalId(UUID.fromString(orderId)).orElseThrow().getApprovedAt()).isNull();
    }

    @Test
    void simulatedMethods_areRejectedForNewPurchases() throws Exception {
        String token = registerCustomer();
        String orderId = order(token);

        for (String method : List.of("CASH", "CREDIT_CARD", "DEBIT_CARD")) {
            pay(token, orderId, method).andExpect(status().isConflict());
        }

        assertThat(paymentRepository.findByOrder_ExternalId(UUID.fromString(orderId))).isEmpty();
        assertThat(statusOf(orderId)).isEqualTo(OrderStatus.PENDING_PAYMENT);
    }

    @Test
    void simultaneousChoices_leaveASinglePendingPayment() throws Exception {
        String token = registerCustomer();
        String orderId = order(token);

        var first = CompletableFuture.supplyAsync(() -> statusCode(token, orderId));
        var second = CompletableFuture.supplyAsync(() -> statusCode(token, orderId));

        assertThat(List.of(first.get(), second.get())).containsOnly(200);
        assertThat(paymentRepository.findByOrder_ExternalId(UUID.fromString(orderId)).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void payments_areVisibleToTheirOwnerAndToWhoCanConfirmThem() throws Exception {
        String owner = registerCustomer();
        String stranger = registerCustomer();
        String employee = employeeToken();
        String orderId = order(owner);
        pay(owner, orderId, "TRANSFER");

        pay(stranger, orderId, "TRANSFER").andExpect(status().isForbidden());
        read(stranger, orderId).andExpect(status().isForbidden());
        read(owner, orderId).andExpect(status().isOk());
        read(employee, orderId).andExpect(status().isOk());
        read(adminToken(), orderId).andExpect(status().isOk());
        // Confirmar no es elegir el medio de pago del cliente.
        pay(employee, orderId, "TRANSFER").andExpect(status().isForbidden());

        assertThat(permitsOf(employee)).contains("PAYMENT_CONFIRM", "PAYMENT_READ").doesNotContain("PAYMENT_CREATE");
        assertThat(permitsOf(owner)).doesNotContain("PAYMENT_CONFIRM");
    }

    @Test
    void notifications_belongOnlyToTheirOwner() throws Exception {
        String ownerEmail = "duenio-" + shortId() + "@test.com";
        String owner = registerCustomer(ownerEmail);
        String stranger = registerCustomer();
        UUID ownerId = userRepository.findByEmail(ownerEmail).orElseThrow().getExternalId();

        String created = mockMvc.perform(post("/api/notifications")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\": \"" + ownerId + "\", \"message\": \"Hola\", \"type\": \"ORDER_CREATED\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.externalId");

        mockMvc.perform(get("/api/notifications/user/{id}", ownerId).header(HttpHeaders.AUTHORIZATION, bearer(stranger)))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/notifications/{id}/read", id).header(HttpHeaders.AUTHORIZATION, bearer(stranger)))
                .andExpect(status().isNotFound());
        mockMvc.perform(patch("/api/notifications/user/{id}/read-all", ownerId).header(HttpHeaders.AUTHORIZATION, bearer(stranger)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/notifications/user/{id}", ownerId).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].read").value(false));

        mockMvc.perform(patch("/api/notifications/{id}/read", id).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/notifications/user/{id}/read-all", ownerId).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isNoContent());
    }

    // ------------------------------------------------------------------ armado

    private String order(String token) throws Exception {
        ProductVariantEntity variant = createVariant(5);
        mockMvc.perform(post("/api/carts/items")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productVariantId\": \"" + variant.getExternalId() + "\", \"quantity\": 1}"));
        return JsonPath.read(mockMvc.perform(post("/api/carts/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .param("deliveryType", "PICKUP"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.externalId");
    }

    private ResultActions pay(String token, String orderId, String method) throws Exception {
        return mockMvc.perform(post("/api/payments/pay")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\": \"" + orderId + "\", \"paymentMethod\": \"" + method + "\"}"));
    }

    private int statusCode(String token, String orderId) {
        try {
            return pay(token, orderId, "TRANSFER").andReturn().getResponse().getStatus();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private ResultActions read(String token, String orderId) throws Exception {
        return mockMvc.perform(get("/api/payments/order/{id}", orderId).header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private OrderStatus statusOf(String orderId) {
        return transaction().execute(s -> orderRepository.findByExternalId(UUID.fromString(orderId)).orElseThrow().getStatus());
    }

    private String employeeToken() throws Exception {
        String email = "empleado-" + shortId() + "@test.com";
        userService.create(UserRequestDTO.builder().birthDate(LocalDate.now().minusYears(30))
                .email(email).name("Empleado").lastName("Test").password(PASSWORD).role(Roles.ROLE_EMPLOYEE).build());
        return login(email, PASSWORD);
    }

    /** Los permisos que viajan en el token. */
    private static String permitsOf(String token) {
        return new String(java.util.Base64.getUrlDecoder().decode(token.split("\\.")[1]));
    }
}
