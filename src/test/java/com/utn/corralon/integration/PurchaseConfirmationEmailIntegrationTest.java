package com.utn.corralon.integration;

import com.utn.corralon.features.payment.service.IPaymentService;
import com.utn.corralon.features.payment.entity.PaymentResolution;
import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.util.ServerSetupTest;
import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.features.address.entity.AddressEntity;
import com.utn.corralon.features.address.repository.AddressRepository;
import com.utn.corralon.features.notifications.config.MailProperties;
import com.utn.corralon.features.notifications.service.AfterCommitEmailService;
import com.utn.corralon.features.notifications.service.EmailService;
import com.utn.corralon.features.notifications.service.EmailTemplateRenderer;
import com.utn.corralon.features.order.entity.OrderEntity;
import com.utn.corralon.features.order.enums.OrderStatus;
import com.utn.corralon.features.order.repository.OrderRepository;
import com.utn.corralon.features.orderItem.entity.OrderItemEntity;
import com.utn.corralon.features.payment.entity.PaymentEntity;
import com.utn.corralon.features.payment.entity.PaymentStatus;
import com.utn.corralon.features.payment.repository.PaymentRepository;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.user.entity.UserEntity;
import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.web.servlet.ResultActions;

import java.text.NumberFormat;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Correo de compra confirmada de punta a punta: compra y pago por HTTP contra MySQL (base exclusiva de
 * pruebas) y el correo viaja por la cadena REAL (AfterCommitEmailService -> EmailService -> SMTP) hacia un
 * servidor GreenMail en memoria. No sale nada a Brevo ni a ninguna red.
 *
 * La base de integracion reemplaza IEmailService por un mock; aca ese mock reenvia a la cadena real, y como
 * la llamada ocurre dentro de la transaccion del negocio, el envio queda diferido hasta el commit igual que
 * en produccion.
 */
class PurchaseConfirmationEmailIntegrationTest extends AbstractHttpIntegrationTest {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale.of("es", "AR"));

    @RegisterExtension
    static final GreenMailExtension GREEN_MAIL = new GreenMailExtension(ServerSetupTest.SMTP.dynamicPort())
            .withPerMethodLifecycle(true);

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private AddressRepository addressRepository;

    @Autowired
    private IPaymentService paymentService;

    // ------------------------------------------------------------------ armado

    /** Conecta el IEmailService simulado con el envio real hacia el servidor SMTP indicado. */
    private void routeEmailsTo(boolean enabled, int smtpPort) {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost("127.0.0.1");
        sender.setPort(smtpPort);
        sender.setDefaultEncoding("UTF-8");

        MailProperties properties = new MailProperties(enabled, "tienda@vinoteca.test", "Vinoteca", "", "false",
                Duration.ofSeconds(2), Duration.ofSeconds(5), Duration.ofSeconds(5), false);
        AfterCommitEmailService chain = new AfterCommitEmailService(
                new EmailService(sender, properties, new EmailTemplateRenderer("http://localhost:4200")));

        doAnswer(call -> {
            chain.sendOrderCreatedEmail(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            return null;
        }).when(emailService).sendOrderCreatedEmail(any(), any(), any());
        doAnswer(call -> {
            chain.sendPurchaseConfirmationEmail(call.getArgument(0), call.getArgument(1),
                    call.getArgument(2), call.getArgument(3));
            return null;
        }).when(emailService).sendPurchaseConfirmationEmail(any(), any(), any(), any());
    }

    private void routeEmailsToGreenMail() {
        routeEmailsTo(true, GREEN_MAIL.getSmtp().getServerSetup().getPort());
    }

    private void addToCart(String token, ProductVariantEntity variant, int quantity) throws Exception {
        mockMvc.perform(post("/api/carts/items")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productVariantId\": \"" + variant.getExternalId() + "\", \"quantity\": " + quantity + "}"))
                .andReturn();
    }

    private ResultActions checkout(String token, String deliveryType, UUID addressId, String key) throws Exception {
        var request = post("/api/carts/checkout")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .header("Idempotency-Key", key)
                .param("deliveryType", deliveryType);
        if (addressId != null) {
            request = request.param("addressId", addressId.toString());
        }
        return mockMvc.perform(request);
    }

    private String checkoutPickup(String token) throws Exception {
        ResultActions result = checkout(token, "PICKUP", null, UUID.randomUUID().toString());
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.externalId");
    }

    /** El cliente elige el medio y, si se acepto, llega la confirmacion. Devuelve el estado de lo primero. */
    private int pay(String token, String orderId) throws Exception {
        int status = choose(token, orderId);
        if (status == 200) {
            confirmPayment(orderId);
        }
        return status;
    }

    private int choose(String token, String orderId) throws Exception {
        return mockMvc.perform(post("/api/payments/pay")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\": \"" + orderId + "\", \"paymentMethod\": \"TRANSFER\"}"))
                .andReturn().getResponse().getStatus();
    }

    private List<MimeMessage> messagesWithSubject(String prefix) throws Exception {
        List<MimeMessage> found = new ArrayList<>();
        for (MimeMessage message : GREEN_MAIL.getReceivedMessages()) {
            if (message.getSubject() != null && message.getSubject().startsWith(prefix)) {
                found.add(message);
            }
        }
        return found;
    }

    private OrderEntity storedOrder(String orderId) {
        return transaction().execute(status -> {
            OrderEntity order = orderRepository.findByExternalId(UUID.fromString(orderId)).orElseThrow();
            order.getItems().size();   // carga los items (relacion perezosa)
            order.getUser().getEmail();
            return order;
        });
    }

    /** Monto como lo muestra el correo, con cualquier tipo de espacio normalizado a uno comun. */
    private static String money(java.math.BigDecimal amount) {
        return spaces(NumberFormat.getCurrencyInstance(Locale.of("es", "AR")).format(amount));
    }

    private static String spaces(String text) {
        return text.replaceAll("[\\s\\u00a0\\u202f]+", " ");
    }

    private static String bodyOf(Part part, String mimeType) throws Exception {
        if (part.isMimeType(mimeType)) {
            return (String) part.getContent();
        }
        if (part.isMimeType("multipart/*")) {
            Multipart multipart = (Multipart) part.getContent();
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart child = multipart.getBodyPart(i);
                String found = bodyOf(child, mimeType);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** Da tiempo a que lleguen los correos que no deberian llegar (para afirmar que NO llegaron). */
    private static void settle() throws InterruptedException {
        Thread.sleep(700);
    }

    // ------------------------------------------------------------------ envio correcto

    @Test
    void anApprovedPayment_sendsOneConfirmation_withTheStoredOrderAndPaymentData() throws Exception {
        routeEmailsToGreenMail();
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(10);
        addToCart(token, variant, 2);
        String orderId = checkoutPickup(token);

        assertThat(pay(token, orderId)).isEqualTo(200);

        assertThat(GREEN_MAIL.waitForIncomingEmail(5000, 2)).isTrue();   // pedido recibido + compra confirmada
        List<MimeMessage> confirmations = messagesWithSubject("Compra confirmada");
        assertThat(confirmations).hasSize(1);

        OrderEntity order = storedOrder(orderId);
        PaymentEntity payment = paymentRepository.findByOrder_ExternalId(UUID.fromString(orderId)).orElseThrow();
        OrderItemEntity item = order.getItems().get(0);
        MimeMessage message = confirmations.get(0);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.APPROVED);
        // Destinatario y datos: los de la base, no los de la solicitud.
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo(order.getUser().getEmail());
        assertThat(message.getSubject()).isEqualTo(
                "Compra confirmada: pedido #" + order.getExternalId().toString().substring(0, 8).toUpperCase(Locale.ROOT));

        for (String body : Arrays.asList(spaces(bodyOf(message, "text/html")), spaces(bodyOf(message, "text/plain")))) {
            assertThat(body)
                    .contains(item.getProductNameSnapshot())
                    .contains(money(item.getUnitPrice()))
                    .contains(money(item.getSubtotal()))
                    .contains(money(order.getTotal()))
                    .contains("Subtotal")
                    .contains("Retiro en el local")
                    .contains("Fecha de compra")
                    .contains(DATE_TIME.format(payment.getApprovedAt()));
        }
        assertThat(bodyOf(message, "text/plain")).contains("Cantidad: 2");
    }

    @Test
    void beforePaying_onlyTheReceivedNoticeIsSent_neverAConfirmation() throws Exception {
        routeEmailsToGreenMail();
        String token = registerCustomer();
        addToCart(token, createVariant(10), 1);

        checkoutPickup(token);

        assertThat(GREEN_MAIL.waitForIncomingEmail(5000, 1)).isTrue();
        settle();
        assertThat(messagesWithSubject("Recibimos tu pedido")).hasSize(1);
        assertThat(messagesWithSubject("Compra confirmada")).isEmpty();
    }

    @Test
    void aHomeDeliveryConfirmation_showsTheStoredDeliveryAddress() throws Exception {
        routeEmailsToGreenMail();
        String email = "envio-" + shortId() + "@test.com";
        String token = registerCustomer(email);
        UserEntity buyer = userRepository.findByEmail(email).orElseThrow();
        AddressEntity address = transaction().execute(status -> addressRepository.save(AddressEntity.builder()
                        .countryCode("AR").latitude(new java.math.BigDecimal("-38.005500"))
                        .longitude(new java.math.BigDecimal("-57.542600")).locationConfirmedAt(java.time.LocalDateTime.now())
                .street("Av. Siempre Viva").streetNumber("742").city("Mar del Plata").zipCode("7600").active(true)
                .user(userRepository.getReferenceById(buyer.getId())).build()));
        addToCart(token, createVariant(10), 1);

        ResultActions result = checkout(token, "DELIVERY", address.getExternalId(), UUID.randomUUID().toString());
        String orderId = JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.externalId");
        assertThat(pay(token, orderId)).isEqualTo(200);

        assertThat(GREEN_MAIL.waitForIncomingEmail(5000, 2)).isTrue();
        MimeMessage message = messagesWithSubject("Compra confirmada").get(0);
        assertThat(bodyOf(message, "text/html")).contains("Envío a domicilio").contains("Av. Siempre Viva 742")
                .contains("Mar del Plata").doesNotContain("Retiro en el local");
        assertThat(bodyOf(message, "text/plain")).contains("Envío a domicilio").contains("Av. Siempre Viva 742");
    }

    // ------------------------------------------------------------------ sin duplicados

    @Test
    void payingTwice_failsTheSecondTime_andSendsNoSecondConfirmation() throws Exception {
        routeEmailsToGreenMail();
        String token = registerCustomer();
        addToCart(token, createVariant(10), 1);
        String orderId = checkoutPickup(token);

        assertThat(pay(token, orderId)).isEqualTo(200);
        assertThat(pay(token, orderId)).isGreaterThanOrEqualTo(400);
        assertThat(pay(token, orderId)).isGreaterThanOrEqualTo(400);

        assertThat(GREEN_MAIL.waitForIncomingEmail(5000, 2)).isTrue();
        settle();
        assertThat(messagesWithSubject("Compra confirmada")).hasSize(1);
    }

    @Test
    void twoSimultaneousConfirmations_applyOnce_andSendOneConfirmation() throws Exception {
        routeEmailsToGreenMail();
        String token = registerCustomer();
        addToCart(token, createVariant(10), 1);
        String orderId = checkoutPickup(token);
        assertThat(choose(token, orderId)).isEqualTo(200);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<PaymentResolution> results = new ArrayList<>();
        try {
            List<Future<PaymentResolution>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                Callable<PaymentResolution> task = () -> {
                    go.await();
                    return paymentService.approve(UUID.fromString(orderId));
                };
                futures.add(pool.submit(task));
            }
            go.countDown();
            for (Future<PaymentResolution> future : futures) {
                results.add(future.get(120, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(results).containsExactlyInAnyOrder(PaymentResolution.APPLIED, PaymentResolution.ALREADY_APPLIED);
        assertThat(GREEN_MAIL.waitForIncomingEmail(5000, 2)).isTrue();
        settle();
        assertThat(messagesWithSubject("Compra confirmada")).hasSize(1);
    }

    @Test
    void repeatingTheCheckoutWithTheSameKey_sendsNoNewEmail() throws Exception {
        routeEmailsToGreenMail();
        String token = registerCustomer();
        addToCart(token, createVariant(10), 1);
        String key = UUID.randomUUID().toString();

        checkout(token, "PICKUP", null, key).andReturn();
        int replayStatus = checkout(token, "PICKUP", null, key).andReturn().getResponse().getStatus();

        assertThat(replayStatus).isEqualTo(200);   // reintento: devuelve el pedido original
        assertThat(GREEN_MAIL.waitForIncomingEmail(5000, 1)).isTrue();
        settle();
        assertThat(GREEN_MAIL.getReceivedMessages()).hasSize(1);
        assertThat(messagesWithSubject("Compra confirmada")).isEmpty();
    }

    // ------------------------------------------------------------------ fallos y configuracion

    @Test
    void anSmtpFailure_doesNotAffectTheOrderNorThePayment() throws Exception {
        routeEmailsTo(true, 9);   // puerto 9 sin servicio: conexion rechazada
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(10);
        addToCart(token, variant, 2);
        String orderId = checkoutPickup(token);

        assertThat(pay(token, orderId)).isEqualTo(200);

        OrderEntity order = storedOrder(orderId);
        PaymentEntity payment = paymentRepository.findByOrder_ExternalId(UUID.fromString(orderId)).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(currentStock(variant)).isEqualTo(8);
        assertThat(GREEN_MAIL.getReceivedMessages()).isEmpty();
    }

    @Test
    void withMailDisabled_thePurchaseWorks_andNothingIsSent() throws Exception {
        routeEmailsTo(false, GREEN_MAIL.getSmtp().getServerSetup().getPort());
        String token = registerCustomer();
        addToCart(token, createVariant(10), 1);
        String orderId = checkoutPickup(token);

        assertThat(pay(token, orderId)).isEqualTo(200);

        settle();
        assertThat(GREEN_MAIL.getReceivedMessages()).isEmpty();
        assertThat(storedOrder(orderId).getStatus()).isEqualTo(OrderStatus.PAID);
    }
}
