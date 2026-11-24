package com.utn.corralon.features.user.service;

import com.utn.corralon.exception.BadRequestException;
import com.utn.corralon.exception.BusinessRuleException;
import com.utn.corralon.exception.ResourceNotFoundException;
import com.utn.corralon.features.auth.CredentialsEntity;
import com.utn.corralon.features.auth.CredentialsRepository;
import com.utn.corralon.features.auth.LoginAttemptService;
import com.utn.corralon.features.auth.PasswordResetTokenService;
import com.utn.corralon.features.emailVerification.service.EmailVerificationService;
import com.utn.corralon.features.notifications.service.IEmailService;
import com.utn.corralon.features.user.dto.ChangePasswordDTO;
import com.utn.corralon.features.user.entity.UserEntity;
import com.utn.corralon.features.user.repository.UserRepository;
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

    private final UserRepository userRepository;
    private final CredentialsRepository credentialsRepository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordResetTokenService tokenService;
    private final LoginAttemptService attemptService;
    private final IEmailService emailService;
    private final EmailVerificationService emailVerificationService;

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
            throw new BusinessRuleException("La nueva contraseña debe ser distinta de la actual.");
        }

        storeNewPassword(account, dto.getNewPassword());
    }

    /**
     * Pedido de recuperacion. No devuelve nada ni falla si el email no existe
     * o la cuenta esta deshabilitada: quien llama no puede distinguir los
     * casos. Lo unico que puede fallar es el limite de intentos, que depende
     * solo de lo que envio el cliente.
     */
    @Transactional
    public void requestReset(String email, String clientAddress) {
        attemptService.registerAttempt("password-reset|" + attemptService.keyFor(email, clientAddress));

        // Cuenta pendiente de verificar su correo: no puede recuperar la contrasena todavia. En lugar
        // del enlace de recuperacion se le envia el de verificacion (con el tope por hora de la
        // cuenta). Si no existe o ya esta verificada, no pasa nada que se pueda distinguir.
        emailVerificationService.resendIfPending(email == null ? null : email.trim());

        // PENDIENTE (etapa de notificaciones): enviar el enlace por correo.
        // Hasta que el modulo de correo este implementado y probado, el
        // pedido se valida y se limita pero NO se entrega ningun enlace, asi
        // que la recuperacion por email no es funcional. Cuando se retome:
        //   findActiveAccount(email).ifPresent(account ->
        //       <enviar buildResetLink(account) a account.user.getEmail()>);
        // sin registrar el enlace en logs y fuera de la transaccion si el
        // envio puede fallar (ver docs/pendientes-notificaciones.md).
    }

    /** Enlace de recuperacion de una cuenta. Lo usara el envio de correo pendiente. */
    String buildResetLink(String email) {
        return findActiveAccount(email)
                .map(account -> frontendUrl + "/reset-password?token=" + URLEncoder.encode(
                        tokenService.issue(account.user.getEmail(), account.credentials.getPassword()),
                        StandardCharsets.UTF_8))
                .orElse(null);
    }

    /** Fija la nueva contrasena con el token recibido por correo. */
    @Transactional
    public void resetPassword(String token, String newPassword, String clientAddress) {
        String attemptKey = "password-reset-confirm|" + attemptService.keyFor("", clientAddress);
        attemptService.registerAttempt(attemptKey);

        // Un unico mensaje para token mal formado, vencido, ya usado o de una
        // cuenta que ya no existe.
        Account account = tokenService.readEmail(token)
                .flatMap(this::findActiveAccount)
                .filter(found -> tokenService.matchesCurrentPassword(token, found.credentials.getPassword()))
                .orElseThrow(() -> {
                    attemptService.registerFailure(attemptKey);
                    return new BadRequestException(INVALID_LINK);
                });

        storeNewPassword(account, newPassword);
        attemptService.registerSuccess(attemptKey);
    }

    private void storeNewPassword(Account account, String rawPassword) {
        String encoded = passwordEncoder.encode(rawPassword);

        // La contrasena se guarda en los dos lugares donde vive hoy.
        account.user.setPassword(encoded);
        account.credentials.setPassword(encoded);
        userRepository.save(account.user);
        credentialsRepository.save(account.credentials);

        emailService.sendPasswordChangedEmail(account.user.getEmail(), account.user.getName());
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
