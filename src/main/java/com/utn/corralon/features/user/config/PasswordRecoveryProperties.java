package com.utn.corralon.features.user.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Recuperacion de contrasena por correo (prefijo app.password-recovery).
 *
 * @param enabled                    interruptor general. Apagado: el pedido no envia ningun correo
 *                                   (tampoco el de verificacion), responde igual que siempre y el
 *                                   restablecimiento se rechaza. El frontend lo consulta en
 *                                   GET /api/auth/password-recovery para mostrar u ocultar la opcion.
 * @param maxRequestsPerHourPerAccount pedidos por hora por cuenta de destino, vengan de donde vengan
 */
@ConfigurationProperties(prefix = "app.password-recovery")
public record PasswordRecoveryProperties(boolean enabled, int maxRequestsPerHourPerAccount) {

    public PasswordRecoveryProperties {
        maxRequestsPerHourPerAccount = maxRequestsPerHourPerAccount <= 0 ? 3 : maxRequestsPerHourPerAccount;
    }

    /** Registra las propiedades como bean. */
    @Configuration
    @EnableConfigurationProperties(PasswordRecoveryProperties.class)
    static class Registration {
    }
}
