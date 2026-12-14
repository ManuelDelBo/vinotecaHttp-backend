package com.utn.vinoteca.features.notifications.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Configuracion del correo (prefijo app.mail). Todo sale de variables de
 * entorno (ver application.yaml y docs/configuracion-correo.md); no hay
 * credenciales en el codigo.
 *
 * @param enabled           si es false no se envia ningun correo
 * @param from              remitente; debe estar verificado en el proveedor
 * @param fromName          nombre visible del remitente
 * @param auth              "true" / "false" / vacio (automatico: con usuario definido, true)
 * @param starttls          "true" / "false" / vacio (automatico: igual que la autenticacion)
 * @param connectionTimeout tiempo maximo para conectar con el servidor SMTP
 * @param readTimeout       tiempo maximo de espera de una respuesta
 * @param writeTimeout      tiempo maximo para escribir en la conexion
 * @param promotionsEnabled habilita el aviso masivo de promociones (bloqueado por defecto)
 */
@ConfigurationProperties(prefix = "app.mail")
public record MailProperties(
        boolean enabled,
        String from,
        String fromName,
        String auth,
        String starttls,
        Duration connectionTimeout,
        Duration readTimeout,
        Duration writeTimeout,
        boolean promotionsEnabled
) {

    public MailProperties {
        from = from == null ? "" : from.trim();
        fromName = fromName == null || fromName.isBlank() ? "Vinoteca" : fromName.trim();
        auth = auth == null ? "" : auth.trim();
        starttls = starttls == null ? "" : starttls.trim();
        connectionTimeout = connectionTimeout == null ? Duration.ofSeconds(5) : connectionTimeout;
        readTimeout = readTimeout == null ? Duration.ofSeconds(10) : readTimeout;
        writeTimeout = writeTimeout == null ? Duration.ofSeconds(10) : writeTimeout;
    }

    /** Autenticacion efectiva: lo explicito manda; si no, se autentica cuando hay usuario. */
    public boolean authenticationEnabled(boolean hasUsername) {
        return auth.isEmpty() ? hasUsername : Boolean.parseBoolean(auth);
    }

    /** STARTTLS efectivo: lo explicito manda; si no, igual que la autenticacion. */
    public boolean startTlsEnabled(boolean hasUsername) {
        return starttls.isEmpty() ? authenticationEnabled(hasUsername) : Boolean.parseBoolean(starttls);
    }
}
