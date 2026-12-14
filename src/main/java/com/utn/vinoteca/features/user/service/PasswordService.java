package com.utn.vinoteca.features.user.service;

import com.utn.vinoteca.features.notifications.service.CustomerNotifier;
import java.util.Locale;
import com.utn.vinoteca.features.user.config.PasswordRecoveryProperties;
import com.utn.vinoteca.features.emailVerification.service.VerificationRateLimiter;
import com.utn.vinoteca.exception.BadRequestException;
import com.utn.vinoteca.exception.BusinessRuleException;
import com.utn.vinoteca.exception.ResourceNotFoundException;
import com.utn.vinoteca.features.auth.CredentialsEntity;
import com.utn.vinoteca.features.auth.CredentialsRepository;
import com.utn.vinoteca.features.auth.LoginAttemptService;
import com.utn.vinoteca.features.auth.PasswordResetTokenService;
import com.utn.vinoteca.features.emailVerification.service.EmailVerificationService;
import com.utn.vinoteca.features.notifications.service.IEmailService;
import com.utn.vinoteca.features.user.dto.ChangePasswordDTO;
import com.utn.vinoteca.features.user.entity.UserEntity;
import com.utn.vinoteca.features.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Cambio y recuperacion de contrasena.
 *
 * Limitacion conocida: cambiar la contrasena no cierra las sesiones que ya
 * estaban abiertas. Sus tokens siguen sirviendo hasta que vencen, porque la
 * aplicacion no guarda ningun dato por usuario que permita invalidarlos
 * (haria falta un cambio de estructura en la base).
 */
@Service
@RequiredArgsConstructor
public class PasswordService {

    static final String INVALID_LINK = "El enlace no es válido o ya venció. Pedí uno nuevo.";
    static final String SAME_PASSWORD = "La nueva contraseña debe ser diferente de la actual.";

    private final UserRepository userRepository;
    private final CredentialsRepository credentialsRepository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordResetTokenService tokenService;
    private final CustomerNotifier customerNotifier;
    private final LoginAttemptService attemptService;
    private final IEmailService emailService;
    private final EmailVerificationService emailVerificationService;
    private final PasswordRecoveryProperties recoveryProperties;
    private final VerificationRateLimiter recoveryLimiter;

    // Direccion del frontend, para armar el enlace del correo.
    @Value("${app.frontend-url:http://localhost:4200}")
    private String frontendUrl;

    /** Cambio de contrasena de quien tiene la sesion iniciada. */
    @Transactional
    public void changePassword(String username, ChangePasswordDTO dto) {
        Account account = findActiveAccount(username)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: ", username));

        if (!passwordEncoder.matches(dto.getCurrentPassword(), account.credentials.getPassword())) {
            throw new BusinessRuleException("La contraseña actual no es correcta.");
        }

        if (passwordEncoder.matches(dto.getNewPassword(), account.credentials.getPassword())) {
            throw new BusinessRuleException(SAME_PASSWORD);
        }

        storeNewPassword(account, dto.getNewPassword());
    }

    /** true si la recuperacion esta habilitada en este servidor (app.password-recovery.enabled). */
    public boolean isRecoveryEnabled() {
        return recoveryProperties.enabled();
    }

    /**
     * Pedido de recuperacion. Responde siempre igual: quien llama no puede distinguir si el email
     * existe, esta deshabilitado, esta pendiente de verificar o la funcion esta apagada. Lo unico que
     * puede fallar es un limite (por correo+IP o por cuenta de destino), que depende solo de lo que
     * envio el cliente y se aplica igual a correos inexistentes.
     *
     * - Cuenta activa y verificada: recibe el enlace de recuperacion (un solo correo, despues de confirmar
     *   la transaccion).
     * - Cuenta pendiente de verificar: NUNCA recibe el de recuperacion; se le reenvia el de verificacion
     *   (con el tope por hora de la cuenta).
     * - Inexistente, deshabilitada o anonimizada: no se envia nada.
     * - Funcion apagada: no se envia nada, ni siquiera la verificacion.
     */
    @Transactional
    public void requestReset(String email, String clientAddress) {
        attemptService.registerAttempt("password-reset|" + attemptService.keyFor(email, clientAddress));

        if (!recoveryProperties.enabled()) {
            return;
        }

        String normalized = email == null ? "" : email.trim();

        // Tope por cuenta de destino: depende solo del correo que envia el cliente.
        recoveryLimiter.checkAccountRecovery(normalized.toLowerCase(Locale.ROOT),
                recoveryProperties.maxRequestsPerHourPerAccount());

        Optional<Account> account = findActiveAccount(normalized);

        if (account.isPresent()) {
            emailService.sendPasswordResetEmail(
                    account.get().user.getEmail(), account.get().user.getName(), resetLinkFor(account.get()));
        } else {
            // Pendiente: recibe la verificacion. Inexistente o deshabilitada: no pasa nada visible.
            emailVerificationService.resendIfPending(normalized);
        }
    }

    /** Enlace de recuperacion de una cuenta (el token lleva la huella de su contrasena actual). */
    private String resetLinkFor(Account account) {
        return frontendUrl + "/reset-password?token=" + URLEncoder.encode(
                tokenService.issue(account.user.getEmail(), account.credentials.getPassword()),
                StandardCharsets.UTF_8);
    }

    /**
     * Fija la nueva contrasena con el token recibido por correo y devuelve el correo (usuario) de la cuenta
     * para que quien llama inicie la sesion DESPUES de confirmada la transaccion.
     *
     * La nueva contrasena no puede ser igual a la vigente: en ese caso se rechaza sin tocar nada y el enlace
     * sigue valido (la contrasena no cambio), asi que se puede reintentar con otra.
     */
    @Transactional
    public String resetPassword(String token, String newPassword, String clientAddress) {
        String attemptKey = "password-reset-confirm|" + attemptService.keyFor("", clientAddress);
        attemptService.registerAttempt(attemptKey);

        // Funcion apagada: los enlaces ya emitidos tampoco sirven.
        if (!recoveryProperties.enabled()) {
            throw new BadRequestException(INVALID_LINK);
        }

        // Un unico mensaje para token mal formado, vencido, ya usado o de una
        // cuenta que ya no existe.
        Account account = tokenService.readEmail(token)
                .flatMap(this::findActiveAccount)
                .filter(found -> tokenService.matchesCurrentPassword(token, found.credentials.getPassword()))
                .orElseThrow(() -> {
                    attemptService.registerFailure(attemptKey);
                    return new BadRequestException(INVALID_LINK);
                });

        if (passwordEncoder.matches(newPassword, account.credentials.getPassword())) {
            throw new BusinessRuleException(SAME_PASSWORD);
        }

        storeNewPassword(account, newPassword);
        attemptService.registerSuccess(attemptKey);

        return account.user.getEmail();
    }

    private void storeNewPassword(Account account, String rawPassword) {
        String encoded = passwordEncoder.encode(rawPassword);

        // La contrasena se guarda en los dos lugares donde vive hoy.
        account.user.setPassword(encoded);
        account.credentials.setPassword(encoded);
        userRepository.save(account.user);
        credentialsRepository.save(account.credentials);

        emailService.sendPasswordChangedEmail(account.user.getEmail(), account.user.getName());
        customerNotifier.passwordChanged(account.user);
    }

    private Optional<Account> findActiveAccount(String email) {
        if (email == null || email.isBlank()) {
            return Optional.empty();
        }

        return userRepository.findByEmail(email)
                .filter(user -> Boolean.TRUE.equals(user.getActive()))
                // Una cuenta pendiente de verificar su correo no cambia ni recupera la contrasena.
                .filter(user -> user.getEmailVerifiedAt() != null)
                .flatMap(user -> credentialsRepository.findByUsername(user.getEmail())
                        .filter(CredentialsEntity::isEnabled)
                        .map(credentials -> new Account(user, credentials)));
    }

    private record Account(UserEntity user, CredentialsEntity credentials) {
    }
}
