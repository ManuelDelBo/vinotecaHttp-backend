package com.utn.vinoteca.features.user.service;

import com.utn.vinoteca.features.address.repository.AddressRepository;
import com.utn.vinoteca.features.auth.CredentialsEntity;
import com.utn.vinoteca.features.auth.CredentialsRepository;
import com.utn.vinoteca.features.cart.repository.CartRepository;
import com.utn.vinoteca.features.emailVerification.repository.EmailVerificationTokenRepository;
import com.utn.vinoteca.features.notifications.repository.NotificationRepository;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.user.entity.UserEntity;
import com.utn.vinoteca.features.user.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Limpieza de registros abandonados: borra las cuentas de CLIENTE que se registraron y nunca
 * confirmaron su correo en {@code abandonedAfterDays} dias (7 por defecto), liberando su correo en
 * users.email y en credentials_entity.username.
 *
 * El enlace de verificacion vence a las 24 horas y eso NO borra la cuenta: la persona puede pedir
 * otro enlace hasta cumplirse los 7 dias desde el registro.
 *
 * Seguridad:
 * - cada cuenta se procesa en su PROPIA transaccion, con la fila bloqueada y las condiciones
 *   revalidadas: una verificacion o una limpieza concurrente (otra instancia) no se pisan, y un
 *   fallo en una cuenta no afecta a las demas;
 * - solo cuentas activas, habilitadas, solo CLIENTE y nunca verificadas;
 * - si la cuenta tiene cualquier dato asociado (pedidos, carrito, direcciones, notificaciones) NO se
 *   fuerza el borrado: se deja como esta;
 * - no envia correos;
 * - se procesa un maximo por corrida para no alargar el proceso (el resto sigue en la proxima).
 */
@Slf4j
@Service
public class AbandonedRegistrationCleanupService {

    static final int BATCH_SIZE = 200;

    private final UserRepository userRepository;
    private final CredentialsRepository credentialsRepository;
    private final EmailVerificationTokenRepository verificationTokens;
    private final OrderRepository orderRepository;
    private final CartRepository cartRepository;
    private final AddressRepository addressRepository;
    private final NotificationRepository notificationRepository;
    private final TransactionTemplate perAccountTransaction;
    private final long abandonedAfterDays;

    public AbandonedRegistrationCleanupService(
            UserRepository userRepository,
            CredentialsRepository credentialsRepository,
            EmailVerificationTokenRepository verificationTokens,
            OrderRepository orderRepository,
            CartRepository cartRepository,
            AddressRepository addressRepository,
            NotificationRepository notificationRepository,
            PlatformTransactionManager transactionManager,
            @Value("${app.email-verification.abandoned-after-days:7}") long abandonedAfterDays) {
        this.userRepository = userRepository;
        this.credentialsRepository = credentialsRepository;
        this.verificationTokens = verificationTokens;
        this.orderRepository = orderRepository;
        this.cartRepository = cartRepository;
        this.addressRepository = addressRepository;
        this.notificationRepository = notificationRepository;
        this.abandonedAfterDays = Math.max(1, abandonedAfterDays);

        this.perAccountTransaction = new TransactionTemplate(transactionManager);
        this.perAccountTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Elimina los registros abandonados a la fecha {@code now}. Devuelve cuantas cuentas se borraron. */
    public int cleanup(LocalDateTime now) {
        LocalDateTime cutoff = now.minusDays(abandonedAfterDays);

        List<Long> candidates = userRepository.findAbandonedRegistrationIds(cutoff, PageRequest.of(0, BATCH_SIZE));

        int removed = 0;
        int kept = 0;

        for (Long id : candidates) {
            try {
                Boolean deleted = perAccountTransaction.execute(status -> deleteIfAbandoned(id, cutoff));

                if (Boolean.TRUE.equals(deleted)) {
                    removed++;
                } else {
                    kept++;
                }
            } catch (RuntimeException e) {
                // Una cuenta que no se puede borrar de forma segura se deja como esta.
                kept++;
                log.warn("Registro abandonado no eliminado (id interno {}): {}", id, e.getClass().getSimpleName());
            }
        }

        if (removed > 0 || kept > 0) {
            log.info("Limpieza de registros abandonados: eliminados={}, conservados={}", removed, kept);
        }

        return removed;
    }

    private boolean deleteIfAbandoned(Long id, LocalDateTime cutoff) {
        // Bloquea la fila y vuelve a mirar el estado confirmado: si mientras tanto se verifico, se
        // deshabilito o ya la borro otra instancia, no se hace nada.
        UserEntity user = userRepository.findByIdForUpdate(id).orElse(null);

        if (user == null
                || user.getEmailVerifiedAt() != null
                || !Boolean.TRUE.equals(user.getActive())
                || user.getCreatedAt() == null
                || !user.getCreatedAt().isBefore(cutoff)
                || UserPurgeService.isAnonymized(user.getEmail())) {
            return false;
        }

        CredentialsEntity credentials = credentialsRepository.findByUsername(user.getEmail()).orElse(null);

        if (credentials == null || !credentials.isEnabled() || !UserPurgeService.isCustomerOnly(credentials)) {
            return false;
        }

        if (orderRepository.existsByUser(user)
                || cartRepository.findByUser(user).isPresent()
                || addressRepository.countAllOfUser(user.getId()) > 0
                || notificationRepository.existsByUser_ExternalId(user.getExternalId())) {
            return false;
        }

        // Sin datos asociados: se borra lo propio de la cuenta, en el orden de las claves foraneas.
        verificationTokens.deleteByUser(user);
        credentialsRepository.delete(credentials);
        userRepository.flush();
        userRepository.delete(user);
        userRepository.flush();

        return true;
    }
}
