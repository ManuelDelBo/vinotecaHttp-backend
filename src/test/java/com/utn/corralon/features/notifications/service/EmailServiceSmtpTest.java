package com.utn.corralon.features.notifications.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.icegreen.greenmail.configuration.GreenMailConfiguration;
import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.util.ServerSetup;
import com.icegreen.greenmail.util.ServerSetupTest;
import com.utn.corralon.features.notifications.config.MailProperties;
import com.utn.corralon.features.notifications.config.MailSetup;
import com.utn.corralon.features.offer.dto.OfferResponseDTO;
import com.utn.corralon.features.order.dto.OrderResponseDTO;
import com.utn.corralon.features.order.enums.DeliveryType;
import com.utn.corralon.features.order.enums.OrderStatus;
import com.utn.corralon.features.orderItem.dto.OrderItemResponseDTO;
import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mock.env.MockEnvironment;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Envio real por SMTP contra un servidor en memoria (GreenMail): sin Docker, sin
 * red externa y sin enviar nada a nadie. Comprueba lo que recibe un servidor SMTP
 * de verdad: remitente, asunto, tildes, texto + HTML y autenticacion.
 */
class EmailServiceSmtpTest {

    private static final String LOGIN = "login@smtp-brevo.com";
    private static final String PASSWORD = "clave-secreta-de-prueba";

    @RegisterExtension
    static final GreenMailExtension GREEN_MAIL = new GreenMailExtension(ServerSetupTest.SMTP.dynamicPort())
            .withConfiguration(GreenMailConfiguration.aConfig().withUser(LOGIN, PASSWORD))
            .withPerMethodLifecycle(true);

    private final EmailTemplateRenderer renderer = new EmailTemplateRenderer("http://localhost:4200");
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final Logger emailLogger = (Logger) LoggerFactory.getLogger(EmailService.class);

    @BeforeEach
    void captureLogs() {
        logs.start();
        emailLogger.addAppender(logs);
    }

    @AfterEach
    void releaseLogs() {
        emailLogger.detachAppender(logs);
    }

    // ------------------------------------------------------------------ armado

    private static MailProperties properties(boolean enabled, boolean promotions) {
        return new MailProperties(enabled, "tienda@vinoteca.test", "Vinoteca", "", "",
                Duration.ofSeconds(2), Duration.ofSeconds(5), Duration.ofSeconds(5), promotions);
    }

    private JavaMailSenderImpl sender(int port, String username, String password) {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost("127.0.0.1");
        sender.setPort(port);
        sender.setDefaultEncoding("UTF-8");
        sender.setUsername(username);
        sender.setPassword(password);
        return sender;
    }

    private EmailService serviceWith(MailProperties properties, JavaMailSenderImpl sender, boolean startTls) {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("spring.mail.host", "127.0.0.1")
                .withProperty("spring.mail.port", String.valueOf(sender.getPort()))
                .withProperty("spring.mail.username", sender.getUsername() == null ? "" : sender.getUsername())
                .withProperty("spring.mail.password", sender.getPassword() == null ? "" : sender.getPassword());

        // Misma preparacion que en la aplicacion; GreenMail no habla TLS, asi que se fuerza sin STARTTLS.
        MailProperties effective = new MailProperties(properties.enabled(), properties.from(), properties.fromName(),
                "", startTls ? "" : "false", properties.connectionTimeout(), properties.readTimeout(),
                properties.writeTimeout(), properties.promotionsEnabled());

        StaticListableBeanFactory beans = new StaticListableBeanFactory(Map.of("sender", sender));
        new MailSetup(effective, environment, beans.getBeanProvider(JavaMailSender.class)).validateAndConfigure();

        return new EmailService(sender, effective, renderer);
    }

    private int port() {
        return GREEN_MAIL.getSmtp().getServerSetup().getPort();
    }

    private static OrderResponseDTO order() {
        OrderResponseDTO order = new OrderResponseDTO();
        order.setExternalId(UUID.fromString("abcdef12-3456-7890-abcd-ef1234567890"));
        order.setStatus(OrderStatus.PENDING_PAYMENT);
        order.setDeliveryType(DeliveryType.PICKUP);
        order.setTotal(new BigDecimal("2900.50"));
        order.setCreatedAt(LocalDateTime.of(2026, 11, 20, 18, 30));
        order.setExpiresAt(LocalDateTime.of(2026, 11, 20, 19, 30));

        OrderItemResponseDTO item = new OrderItemResponseDTO();
        item.setProductName("Malbec Reserva");
        item.setVariantAttribute("750 ml");
        item.setQuantity(2);
        item.setUnitPrice(new BigDecimal("1450.25"));
        item.setSubtotal(new BigDecimal("2900.50"));
        order.setItems(List.of(item));
        return order;
    }

    private static List<String> contentTypes(Part part) throws Exception {
        List<String> found = new ArrayList<>();
        collect(part, found);
        return found;
    }

    private static void collect(Part part, List<String> found) throws Exception {
        if (part.isMimeType("multipart/*")) {
            Multipart multipart = (Multipart) part.getContent();
            found.add(part.getContentType().split(";")[0].toLowerCase());
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart child = multipart.getBodyPart(i);
                collect(child, found);
            }
        } else {
            found.add(part.getContentType().split(";")[0].toLowerCase());
        }
    }

    private static String bodyOf(Part part, String mimeType) throws Exception {
        if (part.isMimeType(mimeType)) {
            return (String) part.getContent();
        }
        if (part.isMimeType("multipart/*")) {
            Multipart multipart = (Multipart) part.getContent();
            for (int i = 0; i < multipart.getCount(); i++) {
                String found = bodyOf(multipart.getBodyPart(i), mimeType);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ envio

    @Test
    void thePasswordResetEmail_isDelivered_withTheLink_andTheTokenIsNeverLogged() throws Exception {
        EmailService service = serviceWith(properties(true, false), sender(port(), null, null), true);
        String link = "http://localhost:4200/reset-password?token=TOKEN-RECUPERACION-987";

        service.sendPasswordResetEmail("cliente@test.com", "Ana", link);

        MimeMessage[] received = GREEN_MAIL.getReceivedMessages();
        assertThat(received).hasSize(1);
        assertThat(received[0].getSubject()).isEqualTo("Restablecé tu contraseña en Vinoteca HTTP");
        assertThat(received[0].getAllRecipients()[0].toString()).isEqualTo("cliente@test.com");
        assertThat(bodyOf(received[0], "text/html")).contains("Restablecer mi contraseña").contains(link);
        assertThat(bodyOf(received[0], "text/plain")).contains(link);

        String everything = String.join(" | ", logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList());
        assertThat(everything).contains("tipo=recuperacion-contrasena")
                .doesNotContain("TOKEN-RECUPERACION-987").doesNotContain("reset-password");
    }

    @Test
    void sendsAnHtmlAndPlainTextEmail_withTheRightSenderAndAccents() throws Exception {
        EmailService service = serviceWith(properties(true, false), sender(port(), null, null), true);

        service.sendOrderCreatedEmail("cliente@test.com", "María Peña", order());

        MimeMessage[] received = GREEN_MAIL.getReceivedMessages();
        assertThat(received).hasSize(1);
        MimeMessage message = received[0];

        InternetAddress from = (InternetAddress) message.getFrom()[0];
        assertThat(from.getAddress()).isEqualTo("tienda@vinoteca.test");
        assertThat(from.getPersonal()).isEqualTo("Vinoteca");
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo("cliente@test.com");
        assertThat(message.getSubject()).isEqualTo("Recibimos tu pedido #ABCDEF12");
        assertThat(message.getHeader("Auto-Submitted")).containsExactly("auto-generated");

        assertThat(contentTypes(message)).contains("text/plain", "text/html");
        assertThat(bodyOf(message, "text/html"))
                .contains("María Peña").contains("Recibimos tu pedido").contains("$ 2.900,50")
                .contains("Pagar mi pedido").contains("http://localhost:4200/orders/");
        assertThat(bodyOf(message, "text/plain")).contains("María Peña").contains("Pagalo antes del");
    }

    private static final LocalDateTime PAID_AT = LocalDateTime.of(2026, 11, 20, 18, 31);

    private static OrderResponseDTO paidOrder() {
        OrderResponseDTO order = order();
        order.setStatus(OrderStatus.PAID);
        order.setExpiresAt(null);
        return order;
    }

    @Test
    void thePurchaseConfirmation_arrivesOnce_withHtmlAndPlainText_andTheStoredOrderData() throws Exception {
        EmailService service = serviceWith(properties(true, false), sender(port(), null, null), true);

        service.sendPurchaseConfirmationEmail("cliente@test.com", "María Peña", paidOrder(), PAID_AT);

        MimeMessage[] received = GREEN_MAIL.getReceivedMessages();
        assertThat(received).hasSize(1);
        MimeMessage message = received[0];
        assertThat(message.getSubject()).isEqualTo("Compra confirmada: pedido #ABCDEF12");
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo("cliente@test.com");
        assertThat(contentTypes(message)).contains("multipart/alternative", "text/plain", "text/html");

        // La fecha de compra es la de aprobacion del pago, no la de creacion del pedido (18:30).
        for (String body : new String[]{bodyOf(message, "text/html"), bodyOf(message, "text/plain")}) {
            assertThat(body).contains("María Peña").contains("#ABCDEF12")
                    .contains("20/11/2026 18:31")
                    .contains("Malbec Reserva").contains("750 ml")
                    .contains("$ 1.450,25").contains("$ 2.900,50")
                    .contains("Subtotal").contains("Total")
                    .contains("Retiro en el local")
                    .contains("http://localhost:4200/orders/")
                    .doesNotContain("Pagalo antes");
        }
        assertThat(bodyOf(message, "text/html")).contains("Precio unit.").contains("Gracias por elegir");
        assertThat(bodyOf(message, "text/plain")).contains("Cantidad: 2").contains("Precio unitario: $ 1.450,25");
    }

    @Test
    void otherStatuses_keepUsingTheGenericNotice() throws Exception {
        EmailService service = serviceWith(properties(true, false), sender(port(), null, null), true);

        service.sendOrderStatusChangedEmail("cliente@test.com", "Ana", order(), "CANCELLED");

        MimeMessage[] received = GREEN_MAIL.getReceivedMessages();
        assertThat(received).hasSize(1);
        assertThat(received[0].getSubject()).isEqualTo("Actualizamos tu pedido #ABCDEF12");
    }

    @Test
    void thePurchaseConfirmation_isSkippedWhenDisabled() {
        EmailService service = serviceWith(properties(false, false), sender(port(), null, null), true);

        service.sendPurchaseConfirmationEmail("cliente@test.com", "Ana", paidOrder(), PAID_AT);

        assertThat(GREEN_MAIL.getReceivedMessages()).isEmpty();
        assertThat(logs.list).anyMatch(event -> event.getFormattedMessage().contains("desactivado")
                && event.getFormattedMessage().contains("tipo=compra-confirmada"));
    }

    @Test
    void withoutARecipient_theEmailIsSkipped_withoutErrors() {
        EmailService service = serviceWith(properties(true, false), sender(port(), null, null), true);

        assertThatCode(() -> {
            service.sendPurchaseConfirmationEmail(null, "Ana", paidOrder(), PAID_AT);
            service.sendPurchaseConfirmationEmail("  ", "Ana", paidOrder(), PAID_AT);
            service.sendPurchaseConfirmationEmail("", "Ana", paidOrder(), PAID_AT);
        }).doesNotThrowAnyException();

        assertThat(GREEN_MAIL.getReceivedMessages()).isEmpty();
        assertThat(logs.list).filteredOn(event -> event.getFormattedMessage().contains("sin destinatario")).hasSize(3);
        assertThat(logs.list).noneMatch(event -> event.getFormattedMessage().contains("No se pudo enviar"));
    }

    @Test
    void anSmtpFailure_whileConfirmingAPurchase_isLoggedWithoutDataAndNeverThrown() {
        // Puerto 9 (discard) sin servicio: conexion rechazada.
        EmailService service = serviceWith(properties(true, false), sender(9, null, null), true);

        assertThatCode(() -> service.sendPurchaseConfirmationEmail("ana.perez@test.com", "Ana", paidOrder(), PAID_AT))
                .doesNotThrowAnyException();

        String everything = String.join("\n", logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList());
        assertThat(everything).contains("No se pudo enviar el correo").contains("tipo=compra-confirmada")
                .contains("a***@test.com")
                .doesNotContain("ana.perez@test.com").doesNotContain("Malbec").doesNotContain("2.900");
    }

    @Test
    void aCancellationEmail_carriesTheReason() throws Exception {
        EmailService service = serviceWith(properties(true, false), sender(port(), null, null), true);

        service.sendOrderCancelledEmail("cliente@test.com", "Ana", order(), "Venció el plazo para pagar el pedido.");

        MimeMessage message = GREEN_MAIL.getReceivedMessages()[0];
        assertThat(message.getSubject()).isEqualTo("Tu pedido #ABCDEF12 fue cancelado");
        assertThat(bodyOf(message, "text/html")).contains("Venció el plazo para pagar el pedido.");
    }

    @Test
    void welcomeAndPasswordChangedEmails_areSent() throws Exception {
        EmailService service = serviceWith(properties(true, false), sender(port(), null, null), true);

        service.sendWelcomeEmail("cliente@test.com", "Ana");
        service.sendPasswordChangedEmail("cliente@test.com", "Ana");

        MimeMessage[] received = GREEN_MAIL.getReceivedMessages();
        assertThat(received).extracting(m -> m.getSubject())
                .containsExactly("Te damos la bienvenida a Vinoteca HTTP", "Cambiaste tu contraseña");
    }

    // ------------------------------------------------------------------ interruptores

    @Test
    void whenDisabled_nothingIsSent() {
        EmailService service = serviceWith(properties(false, false), sender(port(), null, null), true);

        service.sendWelcomeEmail("cliente@test.com", "Ana");

        assertThat(GREEN_MAIL.getReceivedMessages()).isEmpty();
        assertThat(logs.list).anyMatch(event -> event.getFormattedMessage().contains("desactivado"));
    }

    @Test
    void promotions_areBlockedByDefault_butTheFeatureIsKept() {
        OfferResponseDTO offer = new OfferResponseDTO(UUID.randomUUID(), "Vendimia", new BigDecimal("15"),
                LocalDateTime.of(2026, 12, 1, 0, 0), LocalDateTime.of(2026, 12, 15, 0, 0), true, List.of());

        serviceWith(properties(true, false), sender(port(), null, null), true)
                .sendNewPromotionEmail("cliente@test.com", "Ana", offer);
        assertThat(GREEN_MAIL.getReceivedMessages()).isEmpty();

        serviceWith(properties(true, true), sender(port(), null, null), true)
                .sendNewPromotionEmail("cliente@test.com", "Ana", offer);
        assertThat(GREEN_MAIL.getReceivedMessages()).hasSize(1);
    }

    // ------------------------------------------------------------------ autenticacion

    @Test
    void withCredentials_itAuthenticatesAgainstTheServer() {
        EmailService service = serviceWith(properties(true, false), sender(port(), LOGIN, PASSWORD), false);

        service.sendWelcomeEmail("cliente@test.com", "Ana");

        assertThat(GREEN_MAIL.getReceivedMessages()).hasSize(1);
    }

    @Test
    void wrongCredentials_sendNothing_andDoNotBreakTheCaller() {
        EmailService service = serviceWith(properties(true, false), sender(port(), LOGIN, "otra-clave"), false);

        assertThatCode(() -> service.sendWelcomeEmail("cliente@test.com", "Ana")).doesNotThrowAnyException();

        assertThat(GREEN_MAIL.getReceivedMessages()).isEmpty();
        assertThat(logs.list).anyMatch(event -> event.getFormattedMessage().contains("No se pudo enviar el correo"));
    }

    // ------------------------------------------------------------------ fallos

    @Test
    void anUnreachableServer_isLogged_andNeverThrown() {
        // Puerto 9 (discard) sin servicio: conexion rechazada.
        EmailService service = serviceWith(properties(true, false), sender(9, null, null), true);

        assertThatCode(() -> service.sendOrderCreatedEmail("cliente@test.com", "Ana", order()))
                .doesNotThrowAnyException();

        assertThat(logs.list).anyMatch(event -> event.getFormattedMessage().contains("No se pudo enviar el correo")
                && event.getFormattedMessage().contains("tipo=pedido-recibido"));
    }

    // ------------------------------------------------------------------ privacidad

    @Test
    void logsNeverContainThePassword_theFullAddress_orTheContent() {
        EmailService good = serviceWith(properties(true, false), sender(port(), LOGIN, PASSWORD), false);
        EmailService bad = serviceWith(properties(true, false), sender(port(), LOGIN, "otra-clave"), false);

        good.sendWelcomeEmail("ana.perez@test.com", "Ana");
        bad.sendOrderCreatedEmail("ana.perez@test.com", "Ana", order());

        String everything = String.join("\n", logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList());

        assertThat(everything).isNotBlank()
                .contains("a***@test.com")
                .doesNotContain("ana.perez@test.com")
                .doesNotContain(PASSWORD).doesNotContain("otra-clave")
                .doesNotContain("Malbec").doesNotContain("http://localhost:4200");
    }

    @Test
    void theServerSetupIsLocalAndDynamic() {
        ServerSetup setup = GREEN_MAIL.getSmtp().getServerSetup();

        assertThat(setup.getBindAddress()).isIn("127.0.0.1", "localhost");
        assertThat(setup.getPort()).isGreaterThan(1024);
    }

    @Test
    void theVerificationEmail_arrivesWithTheConfirmButton_andTheLinkNeverReachesTheLogs() throws Exception {
        EmailService service = serviceWith(properties(true, false), sender(port(), null, null), true);
        String link = "http://localhost:4200/verify-email?token=TOKEN-SECRETO-123";

        service.sendEmailVerificationEmail("cliente@test.com", "Ana", link);
        service.sendEmailChangeConfirmationEmail("nuevo@test.com", "Ana", link);

        MimeMessage[] received = GREEN_MAIL.getReceivedMessages();
        assertThat(received).hasSize(2);
        assertThat(received[0].getSubject()).isEqualTo("Confirmá tu dirección de correo en Vinoteca HTTP");
        assertThat(bodyOf(received[0], "text/html")).contains("Confirmar mi dirección de correo").contains(link);
        assertThat(bodyOf(received[0], "text/plain")).contains(link);
        assertThat(received[1].getSubject()).isEqualTo("Confirmá tu nuevo correo en Vinoteca HTTP");
        assertThat(received[1].getAllRecipients()[0].toString()).isEqualTo("nuevo@test.com");

        String everything = String.join(" | ", logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList());
        assertThat(everything).contains("tipo=verificacion-correo").contains("tipo=cambio-correo")
                .doesNotContain("TOKEN-SECRETO-123").doesNotContain("verify-email");
    }
}
