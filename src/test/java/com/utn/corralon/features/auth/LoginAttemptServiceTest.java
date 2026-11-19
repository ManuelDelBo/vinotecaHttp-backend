package com.utn.corralon.features.auth;

import com.utn.corralon.exception.TooManyLoginAttemptsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * SEG-05. Limite de intentos de login: 5 fallos seguidos bloquean 15 minutos.
 */
class LoginAttemptServiceTest {

    private static final int MAX_ATTEMPTS = 5;
    private static final Duration LOCK = Duration.ofMinutes(15);

    private MutableClock clock;
    private LoginAttemptService service;
    private String key;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-01-10T12:00:00Z"));
        service = new LoginAttemptService(MAX_ATTEMPTS, LOCK, clock);
        key = service.keyFor("ana@test.com", "10.0.0.1");
    }

    @Test
    void allowsFiveFailedAttemptsAndBlocksTheSixth() {
        failTimes(key, MAX_ATTEMPTS);

        assertThatThrownBy(() -> service.registerAttempt(key))
                .isInstanceOf(TooManyLoginAttemptsException.class)
                .hasMessageContaining("15 minuto(s)")
                .extracting(e -> ((TooManyLoginAttemptsException) e).getRetryAfterSeconds())
                .isEqualTo(LOCK.toSeconds());
    }

    @Test
    void aSuccessfulLoginResetsTheCount() {
        failTimes(key, MAX_ATTEMPTS - 1);

        service.registerAttempt(key);
        service.registerSuccess(key);

        // Vuelve a tener los cinco intentos completos.
        failTimes(key, MAX_ATTEMPTS);
        assertThatThrownBy(() -> service.registerAttempt(key))
                .isInstanceOf(TooManyLoginAttemptsException.class);
    }

    @Test
    void theLockEndsAfterFifteenMinutes() {
        failTimes(key, MAX_ATTEMPTS);

        clock.advance(LOCK.minusSeconds(1));
        assertThatThrownBy(() -> service.registerAttempt(key))
                .isInstanceOf(TooManyLoginAttemptsException.class)
                .extracting(e -> ((TooManyLoginAttemptsException) e).getRetryAfterSeconds())
                .isEqualTo(1L);

        clock.advance(Duration.ofSeconds(1));
        assertThatCode(() -> service.registerAttempt(key)).doesNotThrowAnyException();
    }

    @Test
    void attemptsDuringTheLockDoNotExtendIt() {
        failTimes(key, MAX_ATTEMPTS);

        // Insistir cada minuto durante el bloqueo no lo renueva.
        for (int minute = 1; minute < 15; minute++) {
            clock.advance(Duration.ofMinutes(1));
            assertThatThrownBy(() -> service.registerAttempt(key))
                    .isInstanceOf(TooManyLoginAttemptsException.class);
        }

        clock.advance(Duration.ofMinutes(1));
        assertThatCode(() -> service.registerAttempt(key)).doesNotThrowAnyException();
    }

    @Test
    void oldFailuresAreForgottenAfterTheWindow() {
        failTimes(key, MAX_ATTEMPTS - 1);

        clock.advance(LOCK);

        // Los cuatro fallos viejos ya no cuentan: hay cinco intentos de nuevo.
        failTimes(key, MAX_ATTEMPTS);
        assertThatThrownBy(() -> service.registerAttempt(key))
                .isInstanceOf(TooManyLoginAttemptsException.class);
    }

    @Test
    void failingAsAnotherUserFromAnotherAddressDoesNotLockTheOwner() {
        // Un tercero agota los intentos sobre la cuenta de Ana desde su direccion.
        String attackerKey = service.keyFor("ana@test.com", "203.0.113.7");
        failTimes(attackerKey, MAX_ATTEMPTS);
        assertThatThrownBy(() -> service.registerAttempt(attackerKey))
                .isInstanceOf(TooManyLoginAttemptsException.class);

        // Ana, desde la suya, no queda bloqueada.
        assertThatCode(() -> service.registerAttempt(key)).doesNotThrowAnyException();
    }

    @Test
    void theUsernameIsNotCaseOrSpaceSensitive() {
        assertThat(service.keyFor("  Ana@Test.com ", "10.0.0.1")).isEqualTo(key);
        assertThat(service.keyFor(null, null)).isEqualTo("|");
    }

    @Test
    void aBurstOfSimultaneousRequestsCanOnlyTryFivePasswords() throws Exception {
        int requests = 200;
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        CountDownLatch ready = new CountDownLatch(requests);
        CountDownLatch go = new CountDownLatch(1);

        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                results.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    try {
                        // El intento se reserva antes de comprobar la contrasena.
                        service.registerAttempt(key);
                        return true;
                    } catch (TooManyLoginAttemptsException e) {
                        return false;
                    }
                }));
            }

            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            int allowed = 0;
            for (Future<Boolean> result : results) {
                if (result.get(30, TimeUnit.SECONDS)) {
                    allowed++;
                }
            }

            assertThat(allowed).isEqualTo(MAX_ATTEMPTS);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void doesNotGrowWithoutLimitWhenManyUnknownUsersAreTried() {
        for (int i = 0; i < 2_000; i++) {
            service.registerAttempt(service.keyFor("usuario-" + i, "10.0.0.1"));
        }

        clock.advance(LOCK);
        service.registerAttempt(service.keyFor("uno-mas", "10.0.0.1"));

        // Al superar el umbral se descartan las entradas vencidas.
        assertThat(service.trackedKeys()).isEqualTo(1);
    }

    private void failTimes(String attemptKey, int times) {
        for (int i = 0; i < times; i++) {
            service.registerAttempt(attemptKey);
            service.registerFailure(attemptKey);
        }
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
