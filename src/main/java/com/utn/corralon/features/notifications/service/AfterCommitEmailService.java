package com.utn.corralon.features.notifications.service;

import com.utn.corralon.features.notifications.dto.CampaignEmailContent;
import com.utn.corralon.features.offer.dto.OfferResponseDTO;
import com.utn.corralon.features.order.dto.OrderResponseDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;

/**
 * Implementacion de {@link IEmailService} que usan los servicios de negocio.
 *
 * Los correos se envian SOLO despues de que la transaccion en curso se confirma
 * (afterCommit): si la operacion se revierte, no sale ningun correo. Si no hay
 * transaccion activa, se envia de inmediato.
 *
 * Si el envio falla despues del commit, la operacion NO se revierte: el error
 * se registra (ver {@link EmailService}).
 */
@Slf4j
@Primary
@Service
@RequiredArgsConstructor
public class AfterCommitEmailService implements IEmailService {

    private final EmailService delegate;

    /** Lo invoca la tarea asincrona de la campana, fuera de toda transaccion: se envia de inmediato. */
    @Override
    public boolean sendCampaignEmail(String to, String name, CampaignEmailContent campaign) {
        return delegate.sendCampaignEmail(to, name, campaign);
    }

    @Override
    public void sendWelcomeEmail(String to, String name) {
        afterCommit(() -> delegate.sendWelcomeEmail(to, name));
    }

    @Override
    public void sendPasswordChangedEmail(String to, String name) {
        afterCommit(() -> delegate.sendPasswordChangedEmail(to, name));
    }

    @Override
    public void sendPasswordResetEmail(String to, String name, String resetLink) {
        afterCommit(() -> delegate.sendPasswordResetEmail(to, name, resetLink));
    }

    @Override
    public void sendEmailVerificationEmail(String to, String name, String verificationLink) {
        afterCommit(() -> delegate.sendEmailVerificationEmail(to, name, verificationLink));
    }

    @Override
    public void sendEmailChangeConfirmationEmail(String to, String name, String confirmationLink) {
        afterCommit(() -> delegate.sendEmailChangeConfirmationEmail(to, name, confirmationLink));
    }

    @Override
    public void sendOrderCreatedEmail(String to, String name, OrderResponseDTO order) {
        afterCommit(() -> delegate.sendOrderCreatedEmail(to, name, order));
    }

    @Override
    public void sendPurchaseConfirmationEmail(String to, String name, OrderResponseDTO order, LocalDateTime paidAt) {
        afterCommit(() -> delegate.sendPurchaseConfirmationEmail(to, name, order, paidAt));
    }

    @Override
    public void sendOrderStatusChangedEmail(String to, String name, OrderResponseDTO order, String newStatus) {
        afterCommit(() -> delegate.sendOrderStatusChangedEmail(to, name, order, newStatus));
    }

    @Override
    public void sendOrderCancelledEmail(String to, String name, OrderResponseDTO order, String reason) {
        afterCommit(() -> delegate.sendOrderCancelledEmail(to, name, order, reason));
    }

    @Override
    public void sendNewPromotionEmail(String to, String name, OfferResponseDTO offer) {
        afterCommit(() -> delegate.sendNewPromotionEmail(to, name, offer));
    }

    private void afterCommit(Runnable send) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    run(send);
                }
            });
            return;
        }

        run(send);
    }

    /** Un fallo al despachar (por ejemplo, cola llena) no debe afectar a quien lo pidio. */
    private void run(Runnable send) {
        try {
            send.run();
        } catch (RuntimeException e) {
            log.error("No se pudo despachar el correo: {}", e.getClass().getSimpleName());
        }
    }
}
