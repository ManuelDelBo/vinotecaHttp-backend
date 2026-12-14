package com.utn.vinoteca.features.emailVerification.service;

import com.utn.vinoteca.exception.TooManyRequestsException;
import com.utn.vinoteca.features.emailVerification.config.EmailVerificationProperties;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Limites aprobados: 60 s entre reenvios, 5 por hora y 10 verificaciones por IP cada 15 minutos. */
class VerificationRateLimiterTest {

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-11-20T12:00:00Z");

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

    private final MutableClock clock = new MutableClock();
    private final VerificationRateLimiter limiter =
            new VerificationRateLimiter(new EmailVerificationProperties(null, null, 0, 0, null, 0, 0), clock);

    @Test
    void theDefaultsAreTheApprovedOnes() {
        EmailVerificationProperties defaults = new EmailVerificationProperties(null, null, 0, 0, null, 0, 0);

        assertThat(defaults.validity()).isEqualTo(Duration.ofHours(24));
        assertThat(defaults.resendInterval()).isEqualTo(Duration.ofSeconds(60));
        assertThat(defaults.maxResendsPerHour()).isEqualTo(5);
        assertThat(defaults.maxVerifyAttemptsPerIp()).isEqualTo(10);
        assertThat(defaults.verifyWindow()).isEqualTo(Duration.ofMinutes(15));
        assertThat(defaults.maxRegistrationsPerIpPerHour()).isEqualTo(10);
        assertThat(defaults.maxResendsPerIpPerHour()).isEqualTo(20);
    }

    @Test
    void tenRegistrationsPerIpPerHour_acrossDifferentEmails() {
        for (int i = 0; i < 10; i++) {
            limiter.checkRegistration("7.7.7.7", "persona" + i + "@test.com");
        }

        assertThatThrownBy(() -> limiter.checkRegistration("7.7.7.7", "otra@test.com"))
                .isInstanceOf(TooManyRequestsException.class);

        // Otra IP no se ve afectada; pasada la hora, la IP vuelve a poder registrar.
        assertThatCode(() -> limiter.checkRegistration("6.6.6.6", "otra@test.com")).doesNotThrowAnyException();
        clock.advance(Duration.ofMinutes(61));
        assertThatCode(() -> limiter.checkRegistration("7.7.7.7", "otra@test.com")).doesNotThrowAnyException();
    }

    @Test
    void fiveRegistrationsPerEmailPerHour_evenFromDifferentIps() {
        for (int i = 0; i < 5; i++) {
            limiter.checkRegistration("10.0.0." + i, "victima@test.com");
        }

        assertThatThrownBy(() -> limiter.checkRegistration("10.0.0.99", "victima@test.com"))
                .isInstanceOf(TooManyRequestsException.class);

        // Otro correo no se ve afectado.
        assertThatCode(() -> limiter.checkRegistration("10.0.0.99", "otro@test.com")).doesNotThrowAnyException();
    }

    @Test
    void twentyResendsPerIpPerHour_acrossDifferentEmails() {
        for (int i = 0; i < 20; i++) {
            limiter.checkResendByIp("5.5.5.5");
        }

        assertThatThrownBy(() -> limiter.checkResendByIp("5.5.5.5"))
                .isInstanceOf(TooManyRequestsException.class);
        assertThatCode(() -> limiter.checkResendByIp("4.4.4.4")).doesNotThrowAnyException();
    }

    @Test
    void aSecondResendWithinSixtySecondsIsRejected_withTheTimeToWait() {
        limiter.checkResend("ana@test.com|1.1.1.1");
        clock.advance(Duration.ofSeconds(20));

        assertThatThrownBy(() -> limiter.checkResend("ana@test.com|1.1.1.1"))
                .isInstanceOfSatisfying(TooManyRequestsException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isBetween(40L, 42L));

        clock.advance(Duration.ofSeconds(41));
        assertThatCode(() -> limiter.checkResend("ana@test.com|1.1.1.1")).doesNotThrowAnyException();
    }

    @Test
    void atMostFiveResendsPerHour_thenItWaitsForTheOldestToExpire() {
        for (int i = 0; i < 5; i++) {
            limiter.checkResend("key");
            clock.advance(Duration.ofSeconds(61));
        }

        // Pasaron mas de 60 s desde el ultimo, pero ya van 5 en la hora.
        assertThatThrownBy(() -> limiter.checkResend("key"))
                .isInstanceOfSatisfying(TooManyRequestsException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isGreaterThan(60L));

        // La mas antigua sale de la ventana de una hora: se puede pedir otra.
        clock.advance(Duration.ofMinutes(56));
        assertThatCode(() -> limiter.checkResend("key")).doesNotThrowAnyException();
    }

    @Test
    void resendKeysAreIndependent() {
        limiter.checkResend("ana@test.com|1.1.1.1");

        assertThatCode(() -> limiter.checkResend("ana@test.com|2.2.2.2")).doesNotThrowAnyException();
        assertThatCode(() -> limiter.checkResend("luis@test.com|1.1.1.1")).doesNotThrowAnyException();
    }

    @Test
    void tenVerificationAttemptsPerIpEveryFifteenMinutes() {
        for (int i = 0; i < 10; i++) {
            limiter.checkVerification("9.9.9.9");
        }

        assertThatThrownBy(() -> limiter.checkVerification("9.9.9.9"))
                .isInstanceOf(TooManyRequestsException.class);

        // Otra IP no se ve afectada.
        assertThatCode(() -> limiter.checkVerification("8.8.8.8")).doesNotThrowAnyException();

        // Pasada la ventana, la IP vuelve a poder intentar.
        clock.advance(Duration.ofMinutes(16));
        assertThatCode(() -> limiter.checkVerification("9.9.9.9")).doesNotThrowAnyException();
    }

    @Test
    void threeRecoveryRequestsPerHourPerAccount_whateverTheOrigin() {
        for (int i = 0; i < 3; i++) {
            limiter.checkAccountRecovery("ana@test.com", 3);
        }

        assertThatThrownBy(() -> limiter.checkAccountRecovery("ana@test.com", 3))
                .isInstanceOfSatisfying(TooManyRequestsException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isPositive());

        // Otra cuenta no se ve afectada.
        assertThatCode(() -> limiter.checkAccountRecovery("luis@test.com", 3)).doesNotThrowAnyException();

        // Pasada la hora, la cuenta vuelve a poder pedir.
        clock.advance(Duration.ofMinutes(61));
        assertThatCode(() -> limiter.checkAccountRecovery("ana@test.com", 3)).doesNotThrowAnyException();
    }
}
