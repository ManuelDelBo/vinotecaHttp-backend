package com.utn.vinoteca.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.enums.DeliveryType;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.orderItem.entity.OrderItemEntity;
import com.utn.vinoteca.features.payment.entity.ApprovalDateSource;
import com.utn.vinoteca.features.payment.entity.PaymentStatus;
import com.utn.vinoteca.features.payment.repository.PaymentRepository;
import com.utn.vinoteca.features.pricing.engine.PriceSource;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.features.user.dto.UserRequestDTO;
import com.utn.vinoteca.features.auth.Roles;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Comprobante de compra: quien lo descarga, en que estados y de donde salen sus datos. */
class OrderReceiptIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Test
    void aConfirmedPurchase_isDownloadedByItsOwnerAndByStaff() throws Exception {
        String email = "comprador-" + shortId() + "@test.com";
        String owner = registerCustomer(email);
        String orderId = paidOrder(owner);

        String number = orderId.substring(0, 8).toUpperCase();
        receipt(owner, orderId)
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PDF_VALUE))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"comprobante-" + number + ".pdf\""))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));

        String text = textOf(owner, orderId);
        assertThat(text).contains("Pedido #" + number, "Ana Lopez", email, "Transferencia bancaria (aprobado)",
                "Retiro en el local", "Malbec", "750 ml", "$ 100,00");

        assertThat(textOf(employeeToken(), orderId)).isEqualTo(text);
        assertThat(textOf(adminToken(), orderId)).isEqualTo(text);
    }

    @Test
    void anotherCustomer_cannotTellTheOrderExists() throws Exception {
        String owner = registerCustomer();
        String stranger = registerCustomer();
        String paid = paidOrder(owner);
        String pending = order(owner);

        receipt(stranger, paid).andExpect(status().isNotFound());
        receipt(stranger, pending).andExpect(status().isNotFound());
        receipt(stranger, UUID.randomUUID().toString()).andExpect(status().isNotFound());
    }

    @Test
    void withoutASession_thereIsNoReceipt() throws Exception {
        String orderId = paidOrder(registerCustomer());

        int code = mockMvc.perform(get("/api/orders/{id}/receipt", orderId)).andReturn().getResponse().getStatus();

        assertThat(code).isIn(401, 403);
    }

    @Test
    void unconfirmedPurchases_haveNoReceipt_evenForStaff() throws Exception {
        String owner = registerCustomer();
        String admin = adminToken();

        String unpaid = order(owner);
        receipt(owner, unpaid).andExpect(status().isConflict());
        chooseTransfer(owner, unpaid);
        receipt(owner, unpaid).andExpect(status().isConflict());
        receipt(admin, unpaid).andExpect(status().isConflict());

        // Cancelado: el pago pendiente queda rechazado.
        mockMvc.perform(post("/api/orders/{id}/cancel", unpaid).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isNoContent());
        receipt(owner, unpaid).andExpect(status().isConflict());
        receipt(admin, unpaid).andExpect(status().isConflict());
    }

    @Test
    void bothStatesAreRequired() throws Exception {
        String owner = registerCustomer();
        String orderId = paidOrder(owner);

        transaction().executeWithoutResult(s -> paymentRepository.findByOrder_ExternalId(UUID.fromString(orderId))
                .orElseThrow().setPaymentStatus(PaymentStatus.REJECTED));
        receipt(owner, orderId).andExpect(status().isConflict());

        transaction().executeWithoutResult(s -> paymentRepository.findByOrder_ExternalId(UUID.fromString(orderId))
                .orElseThrow().setPaymentStatus(PaymentStatus.APPROVED));
        change(orderId, order -> order.setStatus(OrderStatus.PENDING_PAYMENT));
        receipt(owner, orderId).andExpect(status().isConflict());
    }

    @Test
    void laterCatalogChanges_doNotAlterTheReceipt_andTheCustomerNameIsTheCurrentOne() throws Exception {
        String email = "comprador-" + shortId() + "@test.com";
        String owner = registerCustomer(email);
        String orderId = paidOrder(owner);
        String before = textOf(owner, orderId);

        transaction().executeWithoutResult(s -> {
            ProductVariantEntity variant = orderRepository.findByExternalId(UUID.fromString(orderId)).orElseThrow()
                    .getItems().get(0).getProductVariant();
            variant.setAttribute("1500 ml");
            variant.setPrice(new BigDecimal("999.00"));
            variant.getProduct().setName("Otro nombre");
        });
        assertThat(textOf(owner, orderId)).isEqualTo(before);

        transaction().executeWithoutResult(s -> userRepository.findByEmail(email).orElseThrow().setName("Beatriz"));
        assertThat(textOf(owner, orderId)).contains("Beatriz Lopez");
    }

    @Test
    void missingHistory_isReportedAsUnavailable_withoutUsingCurrentData() throws Exception {
        String owner = registerCustomer();
        String orderId = paidOrder(owner);

        change(orderId, order -> {
            order.setDeliveryType(DeliveryType.DELIVERY);
            OrderItemEntity item = order.getItems().get(0);
            item.setProductNameSnapshot(null);
            item.setVariantAttributeSnapshot(null);
        });
        transaction().executeWithoutResult(s -> paymentRepository.findByOrder_ExternalId(UUID.fromString(orderId))
                .orElseThrow().setApprovedAtSource(ApprovalDateSource.RECOVERED_FROM_CREATED_AT));

        assertThat(textOf(owner, orderId))
                .contains("Fecha de confirmación: No disponible", "Dirección: No disponible",
                        "Producto: No disponible", "Variante: No disponible")
                .doesNotContain("Malbec", "750 ml");
    }

    @Test
    void promotions_showTheCommercialDetail_neverTheInternalName() throws Exception {
        String owner = registerCustomer();
        String orderId = paidOrder(owner);

        change(orderId, order -> {
            OrderItemEntity item = order.getItems().get(0);
            item.setOriginalUnitPrice(new BigDecimal("125.00"));
            item.setDiscountAmount(new BigDecimal("25.00"));
            item.setPriceSource(PriceSource.PROMOTION);
            item.setPromotionNameSnapshot("Liquidar deposito viejo");
            item.setPromotionDetailSnapshot("20% OFF");
            order.setItemsOriginalTotal(new BigDecimal("125.00"));
            order.setPromotionsDiscountTotal(new BigDecimal("25.00"));
        });

        for (String token : new String[]{owner, adminToken()}) {
            assertThat(textOf(token, orderId))
                    .contains("Promoción: 20% OFF", "$ 125,00", "-$ 25,00", "$ 100,00")
                    .doesNotContain("Liquidar");
        }
    }

    @Test
    void downloading_changesNothing() throws Exception {
        String owner = registerCustomer();
        String orderId = paidOrder(owner);
        ProductVariantEntity variant = variantOf(orderId);
        int stock = currentStock(variant);
        int movements = movementsOf(variant).size();
        long payments = paymentRepository.count();
        long orders = orderRepository.count();

        receipt(owner, orderId).andExpect(status().isOk());
        receipt(owner, orderId).andExpect(status().isOk());

        assertThat(currentStock(variant)).isEqualTo(stock);
        assertThat(movementsOf(variant)).hasSize(movements);
        assertThat(paymentRepository.count()).isEqualTo(payments);
        assertThat(orderRepository.count()).isEqualTo(orders);
    }

    // ------------------------------------------------------------------ armado

    private String order(String token) throws Exception {
        ProductVariantEntity variant = createVariant(5);
        transaction().executeWithoutResult(s -> productVariantRepository.findById(variant.getId()).orElseThrow()
                .getProduct().setName("Malbec " + shortId()));
        mockMvc.perform(post("/api/carts/items")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productVariantId\": \"" + variant.getExternalId() + "\", \"quantity\": 1}"))
                .andExpect(status().is2xxSuccessful());
        return JsonPath.read(mockMvc.perform(post("/api/carts/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .param("deliveryType", "PICKUP"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.externalId");
    }

    private void chooseTransfer(String token, String orderId) throws Exception {
        mockMvc.perform(post("/api/payments/pay")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\": \"" + orderId + "\", \"paymentMethod\": \"TRANSFER\"}"))
                .andExpect(status().isOk());
    }

    private String paidOrder(String token) throws Exception {
        String orderId = order(token);
        chooseTransfer(token, orderId);
        confirmPayment(orderId);
        return orderId;
    }

    private void change(String orderId, Consumer<OrderEntity> change) {
        transaction().executeWithoutResult(s ->
                change.accept(orderRepository.findByExternalId(UUID.fromString(orderId)).orElseThrow()));
    }

    private ProductVariantEntity variantOf(String orderId) {
        return transaction().execute(s -> {
            ProductVariantEntity variant = orderRepository.findByExternalId(UUID.fromString(orderId)).orElseThrow()
                    .getItems().get(0).getProductVariant();
            variant.getExternalId();
            variant.getStock();
            return variant;
        });
    }

    private ResultActions receipt(String token, String orderId) throws Exception {
        return mockMvc.perform(get("/api/orders/{id}/receipt", orderId)
                .header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private String textOf(String token, String orderId) throws Exception {
        byte[] pdf = receipt(token, orderId).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        return extract(pdf);
    }

    private static String extract(byte[] pdf) throws IOException {
        PdfReader reader = new PdfReader(pdf);
        String text = new PdfTextExtractor(reader).getTextFromPage(1);
        reader.close();
        return text.replaceAll("\\s+", " ");
    }

    private String employeeToken() throws Exception {
        String email = "empleado-" + shortId() + "@test.com";
        userService.create(UserRequestDTO.builder().birthDate(LocalDate.now().minusYears(30))
                .email(email).name("Empleado").lastName("Test").password(PASSWORD).role(Roles.ROLE_EMPLOYEE).build());
        return login(email, PASSWORD);
    }
}
