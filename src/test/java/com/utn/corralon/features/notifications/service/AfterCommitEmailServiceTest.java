package com.utn.corralon.features.notifications.service;

import com.utn.corralon.features.order.dto.OrderResponseDTO;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** Los correos salen solo despues de confirmar la transaccion (nunca por operaciones revertidas). */
class AfterCommitEmailServiceTest {

    /** Administrador de transacciones minimo: conserva el ciclo real de commit/rollback de Spring. */
    private static final class FakeTransactionManager extends AbstractPlatformTransactionManager {
        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }
    }

    private static final java.time.LocalDateTime PAID_AT = java.time.LocalDateTime.of(2026, 11, 20, 18, 31);

    private final EmailService delegate = mock(EmailService.class);
    private final AfterCommitEmailService service = new AfterCommitEmailService(delegate);
    private final TransactionTemplate transaction = new TransactionTemplate(new FakeTransactionManager());

    @Test
    void theEmailIsSentOnlyAfterTheCommit() {
        transaction.executeWithoutResult(status -> {
            service.sendWelcomeEmail("ana@test.com", "Ana");

            // Dentro de la transaccion todavia no salio nada.
            verifyNoInteractions(delegate);
        });

        verify(delegate).sendWelcomeEmail("ana@test.com", "Ana");
    }

    @Test
    void aRolledBackOperation_sendsNothing() {
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            service.sendPasswordChangedEmail("ana@test.com", "Ana");
            throw new IllegalStateException("la operacion fallo");
        })).isInstanceOf(IllegalStateException.class);

        verifyNoInteractions(delegate);
    }

    @Test
    void anOperationMarkedForRollback_sendsNothing() {
        transaction.executeWithoutResult(status -> {
            service.sendOrderCancelledEmail("ana@test.com", "Ana", new OrderResponseDTO(), "motivo");
            status.setRollbackOnly();
        });

        verify(delegate, never()).sendOrderCancelledEmail(any(), any(), any(), any());
    }

    @Test
    void severalEmailsInOneTransaction_areAllSentOnce_afterTheCommit() {
        OrderResponseDTO order = new OrderResponseDTO();

        transaction.executeWithoutResult(status -> {
            service.sendOrderCreatedEmail("ana@test.com", "Ana", order);
            service.sendPurchaseConfirmationEmail("ana@test.com", "Ana", order, PAID_AT);
            verifyNoInteractions(delegate);
        });

        verify(delegate).sendOrderCreatedEmail("ana@test.com", "Ana", order);
        verify(delegate).sendPurchaseConfirmationEmail("ana@test.com", "Ana", order, PAID_AT);
    }

    @Test
    void withoutATransaction_theEmailIsSentRightAway() {
        service.sendWelcomeEmail("ana@test.com", "Ana");

        verify(delegate).sendWelcomeEmail("ana@test.com", "Ana");
    }

    @Test
    void aFailureDispatchingAfterTheCommit_doesNotUndoTheOperation() {
        doThrow(new IllegalStateException("cola llena")).when(delegate).sendWelcomeEmail(any(), any());

        String result = transaction.execute(status -> {
            service.sendWelcomeEmail("ana@test.com", "Ana");
            return "confirmada";
        });

        // La operacion ya estaba confirmada: el error del envio no llega a quien la hizo.
        assertThat(result).isEqualTo("confirmada");
        verify(delegate).sendWelcomeEmail("ana@test.com", "Ana");
    }

    @Test
    void promotionsAreAlsoDeferredUntilTheCommit() {
        transaction.executeWithoutResult(status -> {
            service.sendNewPromotionEmail("ana@test.com", "Ana", null);
            verifyNoInteractions(delegate);
        });

        verify(delegate).sendNewPromotionEmail("ana@test.com", "Ana", null);
    }

    @Test
    void verificationEmails_areAlsoDeferredUntilTheCommit_andNeverSentOnRollback() {
        transaction.executeWithoutResult(status -> {
            service.sendEmailVerificationEmail("ana@test.com", "Ana", "http://localhost:4200/verify-email?token=t");
            service.sendEmailChangeConfirmationEmail("nuevo@test.com", "Ana", "http://localhost:4200/verify-email?token=u");
            verifyNoInteractions(delegate);
        });

        verify(delegate).sendEmailVerificationEmail("ana@test.com", "Ana", "http://localhost:4200/verify-email?token=t");
        verify(delegate).sendEmailChangeConfirmationEmail("nuevo@test.com", "Ana", "http://localhost:4200/verify-email?token=u");

        org.mockito.Mockito.clearInvocations(delegate);

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            service.sendEmailVerificationEmail("otra@test.com", "Ana", "http://localhost:4200/verify-email?token=v");
            throw new IllegalStateException("el registro fallo");
        })).isInstanceOf(IllegalStateException.class);

        verifyNoInteractions(delegate);
    }

    @Test
    void thePasswordResetEmail_isSentOnlyAfterTheCommit_andNeverWhenRolledBack() {
        transaction.executeWithoutResult(status -> {
            service.sendPasswordResetEmail("ana@test.com", "Ana", "http://localhost:4200/reset-password?token=x");

            verifyNoInteractions(delegate);
        });

        verify(delegate).sendPasswordResetEmail("ana@test.com", "Ana", "http://localhost:4200/reset-password?token=x");

        EmailService other = mock(EmailService.class);
        AfterCommitEmailService rollingBack = new AfterCommitEmailService(other);
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            rollingBack.sendPasswordResetEmail("ana@test.com", "Ana", "link");
            throw new IllegalStateException("se revierte");
        })).isInstanceOf(IllegalStateException.class);

        verifyNoInteractions(other);
    }
}
