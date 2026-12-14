package com.utn.vinoteca.features.emailVerification.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Valores de la verificacion de correo (prefijo app.email-verification). Los
 * valores por defecto son los aprobados: 24 horas de vigencia, 60 segundos entre
 * reenvios, 5 por hora y 10 intentos de verificacion por IP cada 15 minutos.
 *
 * @param validity               vigencia de cada token
 * @param resendInterval         minimo entre dos reenvios del mismo correo
 * @param maxResendsPerHour      envios por hora (por correo+IP y por cuenta)
 * @param maxVerifyAttemptsPerIp intentos de verificacion por IP en la ventana
 * @param verifyWindow           ventana del limite de verificaciones
 * @param maxRegistrationsPerIpPerHour registros publicos por IP por hora (cada uno puede enviar un correo a un tercero)
 * @param maxResendsPerIpPerHour       reenvios publicos por IP por hora, sumando todos los correos
 */
@ConfigurationProperties(prefix = "app.email-verification")
public record EmailVerificationProperties(
        Duration validity,
        Duration resendInterval,
        int maxResendsPerHour,
        int maxVerifyAttemptsPerIp,
        Duration verifyWindow,
        int maxRegistrationsPerIpPerHour,
        int maxResendsPerIpPerHour
) {

    public EmailVerificationProperties {
        validity = validity == null ? Duration.ofHours(24) : validity;
        resendInterval = resendInterval == null ? Duration.ofSeconds(60) : resendInterval;
        maxResendsPerHour = maxResendsPerHour <= 0 ? 5 : maxResendsPerHour;
        maxVerifyAttemptsPerIp = maxVerifyAttemptsPerIp <= 0 ? 10 : maxVerifyAttemptsPerIp;
        verifyWindow = verifyWindow == null ? Duration.ofMinutes(15) : verifyWindow;
        maxRegistrationsPerIpPerHour = maxRegistrationsPerIpPerHour <= 0 ? 10 : maxRegistrationsPerIpPerHour;
        maxResendsPerIpPerHour = maxResendsPerIpPerHour <= 0 ? 20 : maxResendsPerIpPerHour;
    }

    /** Registra las propiedades como bean. */
    @Configuration
    @EnableConfigurationProperties(EmailVerificationProperties.class)
    static class Registration {
    }
}
