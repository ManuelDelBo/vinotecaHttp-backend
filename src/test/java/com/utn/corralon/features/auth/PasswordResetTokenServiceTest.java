package com.utn.corralon.features.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * USR-03. Tokens de recuperacion: firmados, con vencimiento de 30 minutos y
 * de un solo uso.
 */
class PasswordResetTokenServiceTest {

    private static final String SECRET = "test-secret-with-enough-length-for-hmac-0123456789";
    private static final String EMAIL = "ana@test.com";
    private static final String HASH = "$2a$10$hash-de-la-contrasena-vigente";

    private MutableClock clock;
    private PasswordResetTokenService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-01-10T12:00:00Z"));
        service = new PasswordResetTokenService(SECRET, clock);
    }

    @Test
    void aFreshTokenIdentifiesTheAccountAndMatchesItsPassword() {
        String token = service.issue(EMAIL, HASH);

        assertThat(service.readEmail(token)).contains(EMAIL);
        assertThat(service.matchesCurrentPassword(token, HASH)).isTrue();
    }

    @Test
    void theTokenExpiresAfterThirtyMinutes() {
        String token = service.issue(EMAIL, HASH);

        clock.advance(Duration.ofMinutes(29).plusSeconds(59));
        assertThat(service.readEmail(token)).contains(EMAIL);

        clock.advance(Duration.ofSeconds(2));
        assertThat(service.readEmail(token)).isEmpty();
        assertThat(service.matchesCurrentPassword(token, HASH)).isFalse();
    }

    @Test
    void theTokenStopsWorkingOnceThePasswordChanges() {
        String token = service.issue(EMAIL, HASH);

        // Tras usarlo (o tras cualquier cambio de contrasena) la huella ya no coincide.
        assertThat(service.matchesCurrentPassword(token, "$2a$10$otra-contrasena")).isFalse();
    }

    @Test
    void aTamperedOrForeignTokenIsRejected() {
        String token = service.issue(EMAIL, HASH);
        String tampered = token.substring(0, token.length() - 3) + "abc";
        String fromAnotherSecret = new PasswordResetTokenService(SECRET + "-otro", clock).issue(EMAIL, HASH);

        assertThat(service.readEmail(tampered)).isEmpty();
        assertThat(service.readEmail(fromAnotherSecret)).isEmpty();
        assertThat(service.readEmail("no-es-un-token")).isEmpty();
        assertThat(service.readEmail("")).isEmpty();
        assertThat(service.readEmail(null)).isEmpty();
    }

    @Test
    void theTokenDoesNotContainThePasswordHash() {
        String token = service.issue(EMAIL, HASH);
        String payload = new String(java.util.Base64.getUrlDecoder().decode(token.split("\\.")[1]));

        assertThat(payload).doesNotContain(HASH);
        assertThat(payload).contains("password-reset");
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
