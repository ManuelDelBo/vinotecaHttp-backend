package com.utn.corralon.features.emailVerification.service;

import com.utn.corralon.config.AppTime;
import java.util.Set;
import java.util.HashSet;
import com.utn.corralon.features.user.dto.VerificationStatus;
import com.utn.corralon.exception.BadRequestException;
import com.utn.corralon.exception.EmailAlreadyVerifiedException;
import com.utn.corralon.exception.BusinessRuleException;
import com.utn.corralon.features.auth.CredentialsEntity;
import com.utn.corralon.features.auth.CredentialsRepository;
import com.utn.corralon.features.emailVerification.config.EmailVerificationProperties;
import com.utn.corralon.features.emailVerification.entity.EmailVerificationTokenEntity;
import com.utn.corralon.features.emailVerification.repository.EmailVerificationTokenRepository;
import com.utn.corralon.features.notifications.service.IEmailService;
import com.utn.corralon.features.user.entity.UserEntity;
import com.utn.corralon.features.user.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Verificacion del correo electronico.
 *
 * - El token es aleatorio (256 bits). En la base solo se guarda su hash
 *   SHA-256; el valor real viaja unicamente en el correo.
 * - Es de un solo uso y vence a las 24 horas. El uso se decide con una
 *   actualizacion atomica, asi que dos verificaciones simultaneas no pueden
 *   gastarlo dos veces.
 * - Esta atado a un usuario y a una direccion: quien lo posee demuestra que
 *   controla esa casilla. El endpoint de verificacion no recibe ningun correo.
 * - Al emitir uno nuevo se invalidan los anteriores del usuario.
 * - Nunca se registra el token ni el enlace en los logs.
 *
 * Los correos se envian despues de confirmar la transaccion (IEmailService).
 */
@Slf4j
@Service
public class EmailVerificationService {

    static final String INVALID_LINK = "El enlace no es válido o ya venció. Pedí uno nuevo.";
    private static final int TOKEN_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final EmailVerificationTokenRepository tokens;
    private final UserRepository userRepository;
    private final CredentialsRepository credentialsRepository;
    private final IEmailService emailService;
    private final com.utn.corralon.features.notifications.service.CustomerNotifier customerNotifier;
    private final VerificationRateLimiter limiter;
    private final EmailVerificationProperties properties;
    private final String frontendUrl;

    public EmailVerificationService(EmailVerificationTokenRepository tokens,
                                    com.utn.corralon.features.notifications.service.CustomerNotifier customerNotifier,
                                    UserRepository userRepository,
                                    CredentialsRepository credentialsRepository,
                                    IEmailService emailService,
                                    VerificationRateLimiter limiter,
                                    EmailVerificationProperties properties,
                                    @Value("${app.frontend-url:http://localhost:4200}") String frontendUrl) {
        this.tokens = tokens;
        this.customerNotifier = customerNotifier;
        this.userRepository = userRepository;
        this.credentialsRepository = credentialsRepository;
        this.emailService = emailService;
        this.limiter = limiter;
        this.properties = properties;
        this.frontendUrl = frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
    }

    // ------------------------------------------------------------------ emision

    /** Verificacion del registro: emite un token para el correo de la cuenta y lo envia. */
    @Transactional
    public void sendRegistrationVerification(UserEntity user) {
        String link = linkFor(issue(user, user.getEmail()));

        emailService.sendEmailVerificationEmail(user.getEmail(), user.getName(), link);
    }

    /** Cambio de correo: el token confirma la direccion NUEVA; la actual sigue vigente hasta entonces. */
    @Transactional
    public void sendEmailChangeConfirmation(UserEntity user, String newEmail) {
        String link = linkFor(issue(user, newEmail));

        emailService.sendEmailChangeConfirmationEmail(newEmail, user.getName(), link);
    }

    /** Direccion nueva pendiente de confirmar, si el usuario pidio un cambio vigente. */
    @Transactional(readOnly = true)
    public Optional<String> pendingEmailOf(UserEntity user) {
        return tokens.findActiveByUser(user, AppTime.now()).stream()
                .map(EmailVerificationTokenEntity::getEmail)
                .filter(email -> !email.equalsIgnoreCase(user.getEmail()))
                .findFirst();
    }

    // ------------------------------------------------------------------ reenvio

    /**
     * Limites del registro publico (por IP y por correo). Se aplica antes de mirar si la
     * cuenta existe, asi que la respuesta 429 no depende de ella.
     */
    public void checkRegistrationAllowed(String email, String clientAddress) {
        limiter.checkRegistration(clientAddress, normalize(email));
    }

    /**
     * Reenvio publico (sin sesion). Responde igual exista o no la cuenta: lo unico
     * que puede fallar es el limite, que depende de lo que envio el cliente.
     */
    @Transactional
    public void resendVerification(String email, String clientAddress) {
        String normalized = normalize(email);

        limiter.checkResendByIp(clientAddress);
        limiter.checkResend("verification|" + normalized + "|" + clientAddress);

        resendIfPending(normalized);
    }

    /**
     * Si la cuenta existe, esta activa y todavia no verifico su correo, le envia un enlace
     * nuevo. Respeta el tope por hora de la cuenta (descarta sin avisar para no revelar nada).
     * Lo usan el reenvio publico y la recuperacion de contrasena.
     */
    @Transactional
    public void resendIfPending(String email) {
        if (email == null || email.isBlank()) {
            return;
        }

        userRepository.findByEmail(email.trim())
                .filter(this::isPendingRegistration)
                .ifPresent(user -> {
                    if (hourlyCapReached(user)) {
                        log.info("Reenvio de verificacion omitido: tope por hora de la cuenta alcanzado");
                        return;
                    }
                    sendRegistrationVerification(user);
                });
    }

    /** Reenvio del correo de confirmacion de un cambio de direccion (con sesion). */
    @Transactional
    public void resendEmailChange(String username) {
        limiter.checkResend("email-change|" + normalize(username));

        UserEntity user = userRepository.findByEmail(username)
                .filter(candidate -> Boolean.TRUE.equals(candidate.getActive()))
                .orElseThrow(() -> new BadRequestException("No hay un cambio de correo pendiente."));

        String pending = pendingEmailOf(user)
                .orElseThrow(() -> new BusinessRuleException("No hay un cambio de correo pendiente."));

        if (hourlyCapReached(user)) {
            throw new BusinessRuleException("Pediste demasiados enlaces. Probá de nuevo en un rato.");
        }

        sendEmailChangeConfirmation(user, pending);
    }

    // ------------------------------------------------------------------ verificacion

    /**
     * Valida el token y verifica el correo. Devuelve el usuario (correo) de la cuenta
     * para que quien llama inicie la sesion.
     *
     * Un unico mensaje para token inexistente, vencido, usado o de una cuenta que ya
     * no puede operar.
     */
    @Transactional
    public String verify(String rawToken, String clientAddress) {
        limiter.checkVerification(clientAddress);

        if (rawToken == null || rawToken.isBlank()) {
            throw new BadRequestException(INVALID_LINK);
        }

        EmailVerificationTokenEntity token = tokens.findByTokenHash(hash(rawToken.trim()))
                .orElseThrow(() -> new BadRequestException(INVALID_LINK));

        LocalDateTime now = AppTime.now();

        UserEntity user = token.getUser();
        CredentialsEntity credentials = credentialsRepository.findByUsername(user.getEmail())
                .orElse(null);

        // Cuenta que ya no puede operar: mismo mensaje que un token invalido, sin dar pistas.
        if (credentials == null || !Boolean.TRUE.equals(user.getActive()) || !credentials.isEnabled()) {
            throw new BadRequestException(INVALID_LINK);
        }

        // Quien trae el token (secreto de 256 bits que solo llego a esa casilla) ve que su
        // cuenta ya esta confirmada: no se consume nada, no se cambia el estado ni se inicia sesion.
        // Solo cuando la direccion del token es la actual de la cuenta; el token de un cambio de
        // correo todavia pendiente (otra direccion) sigue su camino normal.
        if (user.getEmailVerifiedAt() != null && token.getEmail().equalsIgnoreCase(user.getEmail())) {
            throw new EmailAlreadyVerifiedException();
        }

        if (token.getUsedAt() != null || !token.getExpiresAt().isAfter(now)) {
            throw new BadRequestException(INVALID_LINK);
        }

        // Uso unico: solo una de las verificaciones simultaneas llega a 1.
        if (tokens.markUsed(token.getId(), now) != 1) {
            throw new BadRequestException(INVALID_LINK);
        }

        boolean emailChange = !token.getEmail().equalsIgnoreCase(user.getEmail());

        if (emailChange) {
            // Si en el medio otra cuenta tomo esa direccion, no se puede aplicar el cambio
            // (la transaccion se revierte y el token sigue vigente).
            boolean taken = userRepository.findByEmail(token.getEmail())
                    .filter(other -> !other.getId().equals(user.getId()))
                    .isPresent();

            if (taken) {
                throw new BusinessRuleException("Ese correo electrónico ya está en uso por otra cuenta.");
            }

            user.setEmail(token.getEmail());
            credentials.setUsername(token.getEmail());
            credentialsRepository.save(credentials);
        }

        user.setEmailVerifiedAt(now);
        userRepository.save(user);

        // El resto de los tokens del usuario ya no sirven.
        tokens.invalidatePending(user, now);

        // La bienvenida llega al ACTIVAR la cuenta (no al registrarse): una sola vez, porque el
        // token es de un solo uso, y despues de confirmar la transaccion. Un cambio de correo
        // no es una cuenta nueva: no lleva bienvenida.
        if (!emailChange) {
            emailService.sendWelcomeEmail(user.getEmail(), user.getName());
            customerNotifier.accountCreated(user);
        }

        return user.getEmail();
    }

    // ------------------------------------------------------------------ estado de cuenta

    /** Ids de los usuarios con un enlace de registro vigente (una consulta para todo un listado). */
    @Transactional(readOnly = true)
    public Set<Long> usersWithValidLink() {
        return new HashSet<>(tokens.findUserIdsWithValidRegistrationLink(AppTime.now()));
    }

    /** Estado de verificacion de la cuenta a partir de los usuarios con enlace vigente. */
    public static VerificationStatus statusOf(UserEntity user, Set<Long> usersWithValidLink) {
        if (user.getEmailVerifiedAt() != null) {
            return VerificationStatus.VERIFIED;
        }

        return usersWithValidLink.contains(user.getId())
                ? VerificationStatus.PENDING
                : VerificationStatus.LINK_EXPIRED;
    }

    /** Igual que {@link #statusOf(UserEntity, Set)} para una sola cuenta. */
    @Transactional(readOnly = true)
    public VerificationStatus statusOf(UserEntity user) {
        return statusOf(user, user.getEmailVerifiedAt() != null ? Set.of() : usersWithValidLink());
    }

    /** Cuenta nunca verificada, activa y habilitada: solo puede ser un registro pendiente. */
    @Transactional(readOnly = true)
    public boolean isPendingRegistration(UserEntity user) {
        return user.getEmailVerifiedAt() == null
                && Boolean.TRUE.equals(user.getActive())
                && credentialsRepository.findByUsername(user.getEmail())
                .map(CredentialsEntity::isEnabled)
                .orElse(false);
    }

    /** Invalida los enlaces pendientes de un usuario (por ejemplo, al reemplazar su registro). */
    @Transactional
    public void invalidatePending(UserEntity user) {
        tokens.invalidatePending(user, AppTime.now());
    }

    // ------------------------------------------------------------------ interno

    /** Invalida los tokens anteriores y crea uno nuevo para la direccion; devuelve el valor real. */
    private String issue(UserEntity user, String email) {
        LocalDateTime now = AppTime.now();
        tokens.invalidatePending(user, now);

        String raw = newToken();

        tokens.save(EmailVerificationTokenEntity.builder()
                .user(user)
                .email(email)
                .tokenHash(hash(raw))
                .createdAt(now)
                .expiresAt(now.plus(properties.validity()))
                .build());

        return raw;
    }

    private boolean hourlyCapReached(UserEntity user) {
        return tokens.countByUserAndCreatedAtAfter(user, AppTime.now().minusHours(1))
                >= properties.maxResendsPerHour();
    }

    private String linkFor(String rawToken) {
        return frontendUrl + "/verify-email?token=" + URLEncoder.encode(rawToken, StandardCharsets.UTF_8);
    }

    private static String normalize(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private static String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String rawToken) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /** Usado por las pruebas: tokens vigentes de un usuario. */
    List<EmailVerificationTokenEntity> activeTokens(UserEntity user) {
        return tokens.findActiveByUser(user, AppTime.now());
    }
}
