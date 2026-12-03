package com.utn.corralon.features.notifications.service;

import com.utn.corralon.features.notifications.dto.CampaignEmailContent;
import com.utn.corralon.features.offer.dto.OfferResponseDTO;
import com.utn.corralon.features.order.dto.OrderResponseDTO;

import java.time.LocalDateTime;

public interface IEmailService {
    void sendWelcomeEmail(String to, String name);
    void sendPasswordChangedEmail(String to, String name);
    /** Verificacion del correo al registrarse: enlace para confirmar la direccion y activar la cuenta. */
    void sendEmailVerificationEmail(String to, String name, String verificationLink);
    void sendPasswordResetEmail(String to, String name, String resetLink);
    /** Confirmacion de un cambio de correo: se envia a la direccion NUEVA. */
    void sendEmailChangeConfirmationEmail(String to, String name, String confirmationLink);
    void sendOrderCreatedEmail(String to, String name, OrderResponseDTO order);
    /**
     * Compra confirmada: el pago del pedido se aprobo. {@code paidAt} es la fecha de aprobacion del pago
     * (la que quedo guardada en el pago) y se muestra como fecha de compra. Un solo correo por compra.
     */
    void sendPurchaseConfirmationEmail(String to, String name, OrderResponseDTO order, LocalDateTime paidAt);
    /** Aviso generico de cambio de estado (la compra confirmada tiene su propio metodo). */
    void sendOrderStatusChangedEmail(String to, String name, OrderResponseDTO order, String newStatus);
    void sendOrderCancelledEmail(String to, String name, OrderResponseDTO order, String reason);
    void sendNewPromotionEmail(String to, String name, OfferResponseDTO offer);
    /**
     * Correo de una campana a UN destinatario. Es SINCRONICO y devuelve true solo si se entrego al servidor de correo
     * (false si el correo esta desactivado o bloqueado, o si el envio fallo): lo llama la tarea asincrona de la campana.
     */
    boolean sendCampaignEmail(String to, String name, CampaignEmailContent campaign);
}
