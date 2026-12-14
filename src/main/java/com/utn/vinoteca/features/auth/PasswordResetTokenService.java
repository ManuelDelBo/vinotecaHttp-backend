package com.utn.vinoteca.features.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Tokens para restablecer la contrasena. No se guardan en la base.
 *
 * - Firmados: no se pueden fabricar ni alterar.
 * - Vencen a los 30 minutos.
 * - De un solo uso: llevan una huella de la contrasena vigente al emitirlos.
 *   Al cambiar la contrasena la huella deja de coincidir, y el token (y
 *   cualquier otro emitido antes) queda invalido.
 * - Se firman con una clave DERIVADA del secreto de la aplicacion, distinta
 *   de la de los tokens de sesion: un token de recuperacion no sirve para
 *   autenticarse, y un token de sesion no sirve para cambiar una contrasena.
 *
 * Los tokens nunca se escriben en logs.
 */
@Service
public class PasswordResetTokenService {

    public static final Duration VALIDITY = Duration.ofMinutes(30);

    private static final String PURPOSE_CLAIM = "purpose";
    private static final String PURPOSE = "password-reset";
    private static final String FINGERPRINT_CLAIM = "pwd";

    private final SecretKey signingKey;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public PasswordResetTokenService(@Value("${jwt.secret}") String applicationSecret) {
        this(applicationSecret, Clock.systemUTC());
    }

    PasswordResetTokenService(String applicationSecret, Clock clock) {
        this.signingKey = Keys.hmacShaKeyFor(sha256((applicationSecret + "|" + PURPOSE).getBytes(StandardCharsets.UTF_8)));
        this.clock = clock;
    }

    /**
     * @param email               cuenta para la que se emite
     * @param currentPasswordHash contrasena (ya cifrada) vigente al emitir
     */
    public String issue(String email, String currentPasswordHash) {
        Instant now = clock.instant();

        return Jwts.builder()
                .subject(email)
                .claim(PURPOSE_CLAIM, PURPOSE)
                .claim(FINGERPRINT_CLAIM, fingerprint(currentPasswordHash))
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(VALIDITY)))
                .signWith(signingKey)
                .compact();
    }

    /**
     * Email al que pertenece el token, si esta bien firmado, no vencio y es
     * de recuperacion. No comprueba todavia que no se haya usado: para eso
     * esta {@link #matchesCurrentPassword}.
     */
    public Optional<String> readEmail(String token) {
        return parse(token).map(Claims::getSubject);
    }

    /** true si la contrasena no cambio desde que se emitio el token. */
    public boolean matchesCurrentPassword(String token, String currentPasswordHash) {
        return parse(token)
                .map(claims -> claims.get(FINGERPRINT_CLAIM, String.class))
                .map(fingerprint -> MessageDigest.isEqual(
                        fingerprint.getBytes(StandardCharsets.UTF_8),
                        fingerprint(currentPasswordHash).getBytes(StandardCharsets.UTF_8)))
                .orElse(false);
    }

    private Optional<Claims> parse(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }

        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .clock(() -> Date.from(clock.instant()))
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            return PURPOSE.equals(claims.get(PURPOSE_CLAIM, String.class))
                    && claims.getSubject() != null
                    ? Optional.of(claims)
                    : Optional.empty();
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static String fingerprint(String passwordHash) {
        return HexFormat.of().formatHex(
                sha256((passwordHash == null ? "" : passwordHash).getBytes(StandardCharsets.UTF_8)), 0, 16);
    }

    private static byte[] sha256(byte[] value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
