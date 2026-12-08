package com.utn.corralon.features.notifications.service;

import com.utn.corralon.config.AppTime;
import com.utn.corralon.features.notifications.config.MailProperties;
import com.utn.corralon.features.notifications.dto.CampaignEmailContent;
import com.utn.corralon.features.notifications.service.EmailTemplateRenderer.RenderedEmail;
import com.utn.corralon.features.offer.dto.OfferResponseDTO;
import com.utn.corralon.features.order.dto.OrderResponseDTO;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.function.Supplier;

/**
 * Envio real de los correos (SMTP: Brevo en produccion, MailHog en local).
 *
 * No lo usan directamente los servicios de negocio: ellos dependen de
 * {@link IEmailService}, cuya implementacion ({@link AfterCommitEmailService})
 * llama aca recien cuando la transaccion en curso se confirmo.
 *
 * Los envios son asincronos y nunca lanzan excepciones: un fallo se registra
 * (tipo de correo, destinatario enmascarado y causa) y no afecta a la operacion
 * que lo origino. En los logs no aparecen contrasenas, enlaces ni contenidos.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {

    private final JavaMailSender mailSender;
    private final MailProperties properties;
    private final EmailTemplateRenderer renderer;

    @Async("emailTaskExecutor")
    public void sendWelcomeEmail(String to, String name) {
        deliver("bienvenida", to, () -> renderer.welcome(name));
    }

    @Async("emailTaskExecutor")
    public void sendPasswordChangedEmail(String to, String name) {
        deliver("contrasena-cambiada", to, () -> renderer.passwordChanged(name, AppTime.now()));
    }

    /** Enlace para restablecer la contrasena (vence a los 30 minutos). No se registra el enlace. */
    @Async("emailTaskExecutor")
    public void sendPasswordResetEmail(String to, String name, String resetLink) {
        deliver("recuperacion-contrasena", to, () -> renderer.passwordReset(name, resetLink));
    }

    /** Verificacion del correo al registrarse (hace tambien de bienvenida). No se registra el enlace. */
    @Async("emailTaskExecutor")
    public void sendEmailVerificationEmail(String to, String name, String verificationLink) {
        deliver("verificacion-correo", to, () -> renderer.emailVerification(name, verificationLink));
    }

    /** Confirmacion de un cambio de correo: va a la direccion nueva. No se registra el enlace. */
    @Async("emailTaskExecutor")
    public void sendEmailChangeConfirmationEmail(String to, String name, String confirmationLink) {
        deliver("cambio-correo", to, () -> renderer.emailChangeConfirmation(name, to, confirmationLink));
    }

    /** Pedido recibido: el pedido se creo y queda pendiente de pago. */
    @Async("emailTaskExecutor")
    public void sendOrderCreatedEmail(String to, String name, OrderResponseDTO order) {
        deliver("pedido-recibido", to, () -> renderer.orderReceived(name, order));
    }

    /**
     * Compra confirmada: el pago se aprobo. Se arma solo con los datos guardados del pedido y del pago
     * (items, precios, entrega) y la fecha de aprobacion del pago.
     */
    @Async("emailTaskExecutor")
    public void sendPurchaseConfirmationEmail(String to, String name, OrderResponseDTO order, LocalDateTime paidAt) {
        deliver("compra-confirmada", to, () -> renderer.purchaseConfirmed(name, order, paidAt));
    }

    /** Aviso generico de cambio de estado de un pedido (la compra confirmada tiene su propio metodo). */
    @Async("emailTaskExecutor")
    public void sendOrderStatusChangedEmail(String to, String name, OrderResponseDTO order, String newStatus) {
        deliver("estado-pedido", to, () -> renderer.orderStatusChanged(name, order, newStatus));
    }

    @Async("emailTaskExecutor")
    public void sendOrderCancelledEmail(String to, String name, OrderResponseDTO order, String reason) {
        deliver("pedido-cancelado", to, () -> renderer.orderCancelled(name, order, reason));
    }

    /**
     * Aviso de promocion. BLOQUEADO mientras app.mail.promotions-enabled sea false
     * (MAIL_PROMOTIONS_ENABLED): se conserva para la tarea de ofertas, donde hay
     * que definir a quien, cuando y con que condiciones se envia.
     */
    @Async("emailTaskExecutor")
    public void sendNewPromotionEmail(String to, String name, OfferResponseDTO offer) {
        if (!properties.promotionsEnabled()) {
            log.info("Correo omitido (promociones bloqueadas): tipo=promocion destinatario={}",
                    MailMasking.maskEmail(to));
            return;
        }
        deliver("promocion", to, () -> renderer.promotion(name, offer));
    }

    // ------------------------------------------------------------------ interno

    private void deliver(String kind, String to, Supplier<RenderedEmail> content) {
        attempt(kind, to, content);
    }

    /**
     * Correo de campana, SINCRONICO: lo invoca la tarea asincrona de la campana, que recorre los destinatarios de a
     * uno (no se encolan miles de tareas). Devuelve true solo si el mensaje se entrego al servidor de correo.
     */
    public boolean sendCampaignEmail(String to, String name, CampaignEmailContent campaign) {
        if (!properties.promotionsEnabled()) {
            log.info("Correo omitido (promociones bloqueadas): tipo=campana destinatario={}",
                    MailMasking.maskEmail(to));
            return false;
        }
        return attempt("campana", to, () -> renderer.campaign(name, campaign));
    }

    /** @return true si el mensaje se entrego al servidor de correo; false si se omitio o fallo (ya registrado). */
    private boolean attempt(String kind, String to, Supplier<RenderedEmail> content) {
        String masked = MailMasking.maskEmail(to);

        if (!properties.enabled()) {
            log.info("Correo omitido (desactivado): tipo={} destinatario={}", kind, masked);
            return false;
        }

        // Sin destinatario no hay a quien escribir: se omite sin error (y sin armar el correo).
        if (to == null || to.isBlank()) {
            log.warn("Correo omitido (sin destinatario): tipo={}", kind);
            return false;
        }

        try {
            RenderedEmail email = content.get();
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());

            helper.setFrom(properties.from(), properties.fromName());
            helper.setTo(to);
            helper.setSubject(email.subject());
            // Texto plano y HTML en el mismo mensaje (multipart/alternative).
            helper.setText(email.text(), email.html());
            // Mensaje automatico: evita respuestas automaticas en cadena.
            message.setHeader("Auto-Submitted", "auto-generated");
            message.setHeader("X-Auto-Response-Suppress", "All");

            mailSender.send(message);

            log.info("Correo enviado: tipo={} destinatario={}", kind, masked);
            return true;
        } catch (Exception e) {
            // Solo la causa: nunca el contenido, enlaces ni credenciales.
            log.error("No se pudo enviar el correo: tipo={} destinatario={} causa={}", kind, masked, describe(e));
            log.debug("Detalle del fallo de correo", e);
            return false;
        }
    }

    private static String describe(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String message = root.getMessage() == null ? "" : root.getMessage().replaceAll("\\s+", " ").trim();
        return root.getClass().getSimpleName() + (message.isEmpty() ? "" : ": " + message);
    }
}
