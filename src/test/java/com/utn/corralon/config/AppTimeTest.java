package com.utn.corralon.config;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class AppTimeTest {

    @Test
    void theBusinessClockIsAlwaysArgentina_whateverTheJvmZoneIs() {
        Clock clock = new AppTime().argentinaClock();

        assertThat(clock.getZone()).isEqualTo(ZoneId.of("America/Argentina/Buenos_Aires"));
        assertThat(AppTime.ARGENTINA.getId()).isEqualTo("America/Argentina/Buenos_Aires");
    }

    @Test
    void utcInstantsBecomeArgentinaWallTime() {
        Clock fixed = Clock.fixed(Instant.parse("2026-12-01T02:30:00Z"), AppTime.ARGENTINA);

        // 02:30 UTC del 1/12 = 23:30 del 30/11 en Buenos Aires: un cambio de dia que la hora UTC de MySQL se llevaria puesto.
        assertThat(LocalDateTime.now(fixed)).isEqualTo(LocalDateTime.of(2026, 11, 30, 23, 30));
    }
}
