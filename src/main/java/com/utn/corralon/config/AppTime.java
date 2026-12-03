package com.utn.corralon.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/**
 * Zona horaria de negocio para PROMOCIONES y CAMPANAS: siempre hora de Argentina, sin depender de la zona de la JVM
 * ni de la de MySQL. Las fechas de vigencia se guardan y se muestran tal cual (hora local de Argentina).
 *
 * Alcance deliberado: solo lo nuevo usa este reloj. El resto del sistema conserva su comportamiento horario actual.
 */
@Configuration
public class AppTime {

    public static final ZoneId ARGENTINA = ZoneId.of("America/Argentina/Buenos_Aires");
    public static final String ARGENTINA_CLOCK = "argentinaClock";

    @Bean(name = ARGENTINA_CLOCK)
    public Clock argentinaClock() {
        return Clock.system(ARGENTINA);
    }
}
