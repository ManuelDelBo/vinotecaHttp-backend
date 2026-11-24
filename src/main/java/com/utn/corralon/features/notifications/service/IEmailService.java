package com.utn.corralon.features.notifications.service;

import com.utn.corralon.features.offer.dto.OfferResponseDTO;
import com.utn.corralon.features.order.dto.OrderResponseDTO;

public interface IEmailService {
    void sendWelcomeEmail(String to, String name);
    void sendPasswordChangedEmail(String to, String name);
    /** Verificacion del correo al registrarse: enlace para confirmar la direccion y activar la cuenta. */
    void sendEmailVerificationEmail(String to, String name, String verificationLink);
    void sendPasswordResetEmail(String to, String name, String resetLink);
    /** Confirmacion de un cambio de correo: se envia a la direccion NUEVA. */
    void sendEmailChangeConfirmationEmail(String to, String name, String confirmationLink);
    void sendOrderCreatedEmail(String to, String name, OrderResponseDTO order);
    void sendOrderStatusChangedEmail(String to, String name, OrderResponseDTO order, String newStatus);
    void sendOrderCancelledEmail(String to, String name, OrderResponseDTO order, String reason);
    void sendNewPromotionEmail(String to, String name, OfferResponseDTO offer);
}
