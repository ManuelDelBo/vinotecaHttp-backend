package com.utn.vinoteca.features.user.service;

import com.utn.vinoteca.exception.BadRequestException;
import com.utn.vinoteca.exception.BusinessRuleException;
import com.utn.vinoteca.exception.ResourceNotFoundException;
import com.utn.vinoteca.features.address.repository.AddressRepository;
import com.utn.vinoteca.features.auth.CredentialsEntity;
import com.utn.vinoteca.features.auth.CredentialsRepository;
import com.utn.vinoteca.features.auth.Roles;
import com.utn.vinoteca.features.cart.repository.CartRepository;
import com.utn.vinoteca.features.emailVerification.repository.EmailVerificationTokenRepository;
import com.utn.vinoteca.features.notifications.repository.NotificationRepository;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.payment.entity.PaymentStatus;
import com.utn.vinoteca.features.payment.repository.PaymentRepository;
import com.utn.vinoteca.features.user.dto.UserPurgeResponseDTO;
import com.utn.vinoteca.features.user.entity.UserEntity;
import com.utn.vinoteca.features.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.UUID;

/**
 * Eliminacion definitiva de clientes deshabilitados, para liberar su correo.
 *
 * - Sin pedidos: se borra todo lo del usuario (direcciones, carrito, notificaciones, tokens,
 *   credenciales y el usuario).
 * - Con pedidos: el usuario NO se puede borrar (los pedidos y pagos lo referencian) y se
 *   ANONIMIZA: pierde correo, nombre, contrasena, roles y todo dato de contacto, pero el
 *   pedido, sus pagos y su snapshot de entrega siguen intactos.
 *
 * En los dos casos el correo original queda libre en users.email y en credentials_entity.username.
 * No hay cambios de esquema: una cuenta anonimizada se reconoce por el dominio {@link #ANONYMIZED_DOMAIN}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserPurgeService {

    /** Dominio reservado (RFC 2606): nunca recibe correo ni se puede registrar. */
    public static final String ANONYMIZED_DOMAIN = "@deleted.invalid";
    static final String ANONYMIZED_PREFIX = "eliminado-";

    public static final String OUTCOME_DELETED = "DELETED";
    public static final String OUTCOME_ANONYMIZED = "ANONYMIZED";

    private final UserRepository userRepository;
    private final CredentialsRepository credentialsRepository;
    private final CartRepository cartRepository;
    private final AddressRepository addressRepository;
    private final NotificationRepository notificationRepository;
    private final EmailVerificationTokenRepository verificationTokens;
    private final OrderRepository orderRepository;
    private final PaymentRepository paymentRepository;
    private final PasswordEncoder passwordEncoder;

    /** true si el correo es el de una cuenta anonimizada (no aparece en los listados). */
    public static boolean isAnonymized(String email) {
        return email != null && email.toLowerCase(Locale.ROOT).endsWith(ANONYMIZED_DOMAIN);
    }

    @Transactional
    public UserPurgeResponseDTO purge(UUID externalId, String confirmEmail, String actorUsername) {
        // Defensa en profundidad: ademas del @PreAuthorize del controlador.
        CredentialsEntity actor = credentialsRepository.findByUsername(actorUsername)
                .filter(credentials -> hasRole(credentials, Roles.ROLE_ADMIN))
                .orElseThrow(() -> new AccessDeniedException("Solo un administrador puede eliminar cuentas."));

        // Bloqueo de la fila: si otro administrador reactiva o elimina la cuenta al mismo tiempo,
        // uno espera al otro y revalida el estado confirmado.
        UserEntity user = userRepository.findByExternalIdForUpdate(externalId)
                .filter(candidate -> !isAnonymized(candidate.getEmail()))
                .orElseThrow(() -> new ResourceNotFoundException("User not found with ID: ", externalId));

        if (actor.getUsername().equalsIgnoreCase(user.getEmail())) {
            throw new BusinessRuleException("No podés eliminar tu propia cuenta.");
        }

        CredentialsEntity credentials = credentialsRepository.findByUsername(user.getEmail())
                .orElseThrow(() -> new ResourceNotFoundException("Credentials not found for user: ", externalId));

        if (!isCustomerOnly(credentials)) {
            throw new BusinessRuleException(
                    "Solo se pueden eliminar definitivamente cuentas de clientes, no cuentas administrativas.");
        }

        if (Boolean.TRUE.equals(user.getActive()) || credentials.isEnabled()) {
            throw new BusinessRuleException(
                    "Solo se pueden eliminar cuentas deshabilitadas. Deshabilitá la cuenta primero.");
        }

        if (confirmEmail == null || !confirmEmail.trim().equalsIgnoreCase(user.getEmail())) {
            throw new BadRequestException("El correo de confirmación no coincide con el de la cuenta.");
        }

        if (orderRepository.existsByUserAndStatus(user, OrderStatus.PENDING_PAYMENT)
                || paymentRepository.existsByOrder_UserAndPaymentStatus(user, PaymentStatus.PENDING)) {
            throw new BusinessRuleException(
                    "La cuenta tiene pedidos o pagos pendientes de resolución. Resolvelos antes de eliminarla.");
        }

        boolean hasHistory = orderRepository.existsByUser(user);

        // Datos que no tienen razon de conservarse en ningun caso.
        verificationTokens.deleteByUser(user);
        notificationRepository.deleteAllByUser_ExternalId(user.getExternalId());
        cartRepository.findByUser(user).ifPresent(cartRepository::delete);

        if (!hasHistory) {
            addressRepository.deleteAllOfUser(user.getId());
            credentialsRepository.delete(credentials);
            userRepository.flush();
            userRepository.delete(user);
            userRepository.flush();

            log.info("Cuenta eliminada definitivamente: externalId={}, modo={}", externalId, OUTCOME_DELETED);
            return new UserPurgeResponseDTO(OUTCOME_DELETED,
                    "La cuenta se eliminó definitivamente y su correo quedó disponible.");
        }

        anonymize(user, credentials);

        log.info("Cuenta anonimizada: externalId={}, modo={}", externalId, OUTCOME_ANONYMIZED);
        return new UserPurgeResponseDTO(OUTCOME_ANONYMIZED,
                "La cuenta tiene pedidos: se anonimizó para conservar el historial y su correo quedó disponible.");
    }

    private void anonymize(UserEntity user, CredentialsEntity credentials) {
        // Las direcciones que ningun pedido usa se borran; las usadas (el pedido las referencia)
        // se vacian: el pedido conserva su propia copia de la entrega.
        addressRepository.deleteNotUsedByOrders(user.getId());
        addressRepository.scrubAllOfUser(user.getId());
        // Las coordenadas ubican el domicilio con precision y el historial no las necesita.
        orderRepository.clearDeliveryLocationOfUser(user.getId());

        String anonymizedEmail = ANONYMIZED_PREFIX + user.getExternalId() + ANONYMIZED_DOMAIN;
        // Hash de un valor aleatorio que nadie conoce: la cuenta no puede iniciar sesion ni recuperarse.
        String unusableHash = passwordEncoder.encode(UUID.randomUUID().toString());

        user.setEmail(anonymizedEmail);
        user.setName("Usuario");
        user.setLastName("eliminado");
        // La fecha de nacimiento tambien es un dato personal: queda un valor neutro (la columna es NOT NULL).
        user.setBirthDate(com.utn.vinoteca.features.user.dto.UserValidationRules.ANONYMIZED_BIRTH_DATE);
        user.setPassword(unusableHash);
        user.setActive(false);

        credentials.setUsername(anonymizedEmail);
        credentials.setPassword(unusableHash);
        credentials.setEnabled(false);
        credentials.setRefreshToken(null);
        if (credentials.getRoles() != null) {
            credentials.getRoles().clear();
        }

        userRepository.save(user);
        credentialsRepository.save(credentials);
        userRepository.flush();
    }

    private static boolean hasRole(CredentialsEntity credentials, Roles role) {
        return credentials.getRoles() != null
                && credentials.getRoles().stream().anyMatch(candidate -> candidate.getRole() == role);
    }

    /** Solo ROLE_CUSTOMER: nunca ADMIN ni EMPLOYEE, ni una cuenta sin roles. */
    static boolean isCustomerOnly(CredentialsEntity credentials) {
        return credentials.getRoles() != null
                && !credentials.getRoles().isEmpty()
                && credentials.getRoles().stream().allMatch(role -> role.getRole() == Roles.ROLE_CUSTOMER);
    }
}
