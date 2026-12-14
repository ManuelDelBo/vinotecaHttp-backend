package com.utn.vinoteca.smoke;

import com.utn.vinoteca.features.notifications.config.MailProperties;
import com.utn.vinoteca.features.notifications.service.EmailService;
import com.utn.vinoteca.features.notifications.service.EmailTemplateRenderer;
import com.utn.vinoteca.features.order.dto.OrderResponseDTO;
import com.utn.vinoteca.features.order.enums.DeliveryType;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.orderItem.dto.OrderItemResponseDTO;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * PRUEBA MANUAL contra MailHog (el contenedor local del docker compose: SMTP 1025, bandeja 8025). Envia UN
 * correo de compra confirmada a una direccion unica y lo busca por la API de MailHog. MailHog no entrega
 * nada afuera: no hay correo real, ni Brevo, ni credenciales. Si MailHog no esta levantado, la prueba se
 * saltea. No forma parte del build (paquete smoke); se ejecuta a mano:
 *
 *   mvn test -Dtest=MailHogSmokeTest
 *
 * No borra nada de la bandeja: el correo queda ahi para verlo en http://localhost:8025.
 */
class MailHogSmokeTest {

    private static final String HOST = "localhost";
    private static final int SMTP_PORT = 1025;
    private static final int UI_PORT = 8025;

    @Test
    void thePurchaseConfirmation_reachesMailHog_withTheOrderDetail() throws Exception {
        assumeTrue(reachable(SMTP_PORT) && reachable(UI_PORT), "MailHog no esta levantado (1025 / 8025).");

        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(HOST);
        sender.setPort(SMTP_PORT);
        sender.setDefaultEncoding("UTF-8");
        MailProperties properties = new MailProperties(true, "tienda@vinoteca.local", "Vinoteca", "", "false",
                Duration.ofSeconds(5), Duration.ofSeconds(10), Duration.ofSeconds(10), false);
        EmailService service = new EmailService(sender, properties, new EmailTemplateRenderer("http://localhost:4200"));

        String to = "smoke-" + UUID.randomUUID().toString().substring(0, 8) + "@vinoteca.local";
        service.sendPurchaseConfirmationEmail(to, "Cliente de prueba", sampleOrder(), LocalDateTime.now());

        String body = null;
        for (int attempt = 0; attempt < 20 && body == null; attempt++) {
            Thread.sleep(250);
            HttpResponse<String> response = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(URI.create("http://" + HOST + ":" + UI_PORT + "/api/v2/search?kind=to&query="
                            + URLEncoder.encode(to, StandardCharsets.UTF_8))).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.body().contains("\"total\":1")) {
                body = response.body();
            }
        }

        assertThat(body).as("el correo llego a MailHog").isNotNull();
        assertThat(body).contains("Compra confirmada").contains("Malbec Reserva");
    }

    private static boolean reachable(int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(HOST, port), 500);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static OrderResponseDTO sampleOrder() {
        OrderResponseDTO order = new OrderResponseDTO();
        order.setExternalId(UUID.randomUUID());
        order.setStatus(OrderStatus.PAID);
        order.setDeliveryType(DeliveryType.PICKUP);
        order.setTotal(new BigDecimal("2900.50"));
        order.setCreatedAt(LocalDateTime.now());

        OrderItemResponseDTO item = new OrderItemResponseDTO();
        item.setProductName("Malbec Reserva");
        item.setVariantAttribute("750 ml");
        item.setQuantity(2);
        item.setUnitPrice(new BigDecimal("1450.25"));
        item.setSubtotal(new BigDecimal("2900.50"));
        order.setItems(List.of(item));
        return order;
    }
}
