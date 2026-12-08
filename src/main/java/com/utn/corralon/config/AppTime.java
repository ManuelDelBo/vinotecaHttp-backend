package com.utn.corralon.config;

import java.time.LocalDateTime;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/**
 * Zona horaria de negocio: siempre hora de Argentina, sin depender de la zona de la JVM ni de la de MySQL. Las fechas
 * se guardan y se muestran tal cual (hora local de Argentina). Ver docs/estadisticas.md.
 */
@Configuration
public class AppTime {

    public static final ZoneId ARGENTINA = ZoneId.of("America/Argentina/Buenos_Aires");
    public static final String ARGENTINA_CLOCK = "argentinaClock";

    /**
     * Fecha y hora actual de Argentina. Es la que se guarda en las columnas DATETIME (hora de pared, sin zona), sin
     * depender de la zona de la JVM ni de la de MySQL.
     */
    public static LocalDateTime now() {
        return LocalDateTime.now(ARGENTINA);
    }

    @Bean(name = ARGENTINA_CLOCK)
    public Clock argentinaClock() {
        return Clock.system(ARGENTINA);
    }
}
