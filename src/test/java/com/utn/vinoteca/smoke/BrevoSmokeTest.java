package com.utn.vinoteca.smoke;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.utn.vinoteca.features.notifications.config.MailProperties;
import com.utn.vinoteca.features.notifications.config.MailSetup;
import com.utn.vinoteca.features.notifications.service.EmailService;
import com.utn.vinoteca.features.notifications.service.EmailTemplateRenderer;
import com.utn.vinoteca.features.order.dto.OrderResponseDTO;
import com.utn.vinoteca.features.order.enums.DeliveryType;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.orderItem.dto.OrderItemResponseDTO;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mock.env.MockEnvironment;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * PRUEBA MANUAL: envia 3 correos REALES con la configuracion de las variables de
 * entorno (Brevo). No forma parte de ningun build ni perfil de Maven y, aunque se
 * la invoque, no hace nada salvo que se den las dos confirmaciones:
 *
 *   MAIL_SMOKE_TO       destinatario de la prueba (una direccion que controles)
 *   MAIL_SMOKE_CONFIRM  tiene que valer exactamente ENVIAR
 *
 * Se ejecuta con scripts/mail-smoke.ps1, que carga el .env sin mostrarlo. Envia:
 * bienvenida, compra confirmada y pedido cancelado, con datos de ejemplo. Consume
 * 3 de los 300 envios diarios del plan gratuito de Brevo.
 */
class BrevoSmokeTest {

    @Test
    void sendsThreeRealEmails() {
        String to = env("MAIL_SMOKE_TO");
        assumeTrue(to != null && "ENVIAR".equals(env("MAIL_SMOKE_CONFIRM")),
                "Prueba manual: definir MAIL_SMOKE_TO y MAIL_SMOKE_CONFIRM=ENVIAR (ver scripts/mail-smoke.ps1).");

        String host = require("MAIL_HOST");
        String port = require("MAIL_PORT");
        String username = env("MAIL_USERNAME") == null ? "" : env("MAIL_USERNAME");
        String password = env("MAIL_PASSWORD") == null ? "" : env("MAIL_PASSWORD");

        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(host);
        sender.setPort(Integer.parseInt(port));
        sender.setUsername(username.isBlank() ? null : username);
        sender.setPassword(password.isBlank() ? null : password);
        sender.setDefaultEncoding("UTF-8");

        MailProperties properties = new MailProperties(true, require("MAIL_FROM"),
                env("MAIL_FROM_NAME") == null ? "Vinoteca" : env("MAIL_FROM_NAME"), "", "",
                Duration.ofSeconds(10), Duration.ofSeconds(20), Duration.ofSeconds(20), false);

        MockEnvironment environment = new MockEnvironment()
                .withProperty("spring.mail.host", host)
                .withProperty("spring.mail.port", port)
                .withProperty("spring.mail.username", username)
                .withProperty("spring.mail.password", password);
        StaticListableBeanFactory beans = new StaticListableBeanFactory(Map.of("sender", sender));
        // La misma validacion y preparacion (autenticacion + STARTTLS) que en la aplicacion.
        new MailSetup(properties, environment, beans.getBeanProvider(JavaMailSender.class)).validateAndConfigure();

        String frontend = env("APP_FRONTEND_URL") == null ? "http://localhost:4200" : env("APP_FRONTEND_URL");
        EmailService service = new EmailService(sender, properties, new EmailTemplateRenderer(frontend));

        Logger logger = (Logger) LoggerFactory.getLogger(EmailService.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);

        try {
            service.sendWelcomeEmail(to, "Cliente de prueba");
            service.sendPurchaseConfirmationEmail(to, "Cliente de prueba", sampleOrder(OrderStatus.PAID), java.time.LocalDateTime.now());
            service.sendOrderCancelledEmail(to, "Cliente de prueba", sampleOrder(OrderStatus.CANCELLED),
                    "Venció el plazo para pagar el pedido.");
        } finally {
            logger.detachAppender(logs);
        }

        List<String> messages = logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        messages.forEach(System.out::println);

        assertThat(messages).noneMatch(message -> message.contains("No se pudo enviar"));
        assertThat(messages).filteredOn(message -> message.startsWith("Correo enviado")).hasSize(3);
    }

    private static OrderResponseDTO sampleOrder(OrderStatus status) {
        OrderResponseDTO order = new OrderResponseDTO();
        order.setExternalId(UUID.randomUUID());
        order.setStatus(status);
        order.setDeliveryType(DeliveryType.PICKUP);
        order.setCreatedAt(LocalDateTime.now());
        order.setExpiresAt(LocalDateTime.now().plusHours(1));
        order.setTotal(new BigDecimal("4350.50"));
        order.setItems(List.of(
                item("Malbec Reserva", "750 ml", 2, "1450.25"),
                item("Torrontés", "750 ml", 1, "1450.00")));
        return order;
    }

    private static OrderItemResponseDTO item(String name, String attribute, int quantity, String price) {
        OrderItemResponseDTO item = new OrderItemResponseDTO();
        item.setProductName(name);
        item.setVariantAttribute(attribute);
        item.setQuantity(quantity);
        item.setUnitPrice(new BigDecimal(price));
        item.setSubtotal(new BigDecimal(price).multiply(BigDecimal.valueOf(quantity)));
        return item;
    }

    private static String env(String name) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String require(String name) {
        String value = env(name);
        if (value == null) {
            throw new IllegalStateException("Falta la variable de entorno " + name);
        }
        return value;
    }
}
