package com.utn.vinoteca.features.notifications.config;

import com.utn.vinoteca.features.notifications.service.MailMasking;
import jakarta.annotation.PostConstruct;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.util.Properties;

/**
 * Prepara y valida el correo al arrancar.
 *
 * - Si el correo esta desactivado (MAIL_ENABLED=false) lo informa y no valida nada.
 * - Si esta activado y la configuracion es invalida, la aplicacion NO arranca y
 *   dice por que: asi un remitente vacio ya no se descubre recien al enviar.
 * - Aplica al emisor de Spring la autenticacion, STARTTLS y los timeouts de SMTP.
 *
 * Nunca registra la contrasena ni datos sensibles.
 */
@Slf4j
@Configuration
@EnableConfigurationProperties(MailProperties.class)
public class MailSetup {

    private final MailProperties properties;
    private final Environment environment;
    private final ObjectProvider<JavaMailSender> mailSender;

    public MailSetup(MailProperties properties,
                     Environment environment,
                     ObjectProvider<JavaMailSender> mailSender) {
        this.properties = properties;
        this.environment = environment;
        this.mailSender = mailSender;
    }

    @PostConstruct
    public void validateAndConfigure() {
        if (!properties.enabled()) {
            log.info("Correo electronico DESACTIVADO (MAIL_ENABLED=false): no se enviara ningun correo.");
            return;
        }

        String host = text("spring.mail.host");
        String username = text("spring.mail.username");
        String password = text("spring.mail.password");
        boolean hasUsername = !username.isBlank();
        boolean production = environment.acceptsProfiles(Profiles.of("prod"));

        validate(host, hasUsername, password, production);
        validateFrontendUrl(production, text("app.frontend-url"));

        boolean auth = properties.authenticationEnabled(hasUsername);
        boolean startTls = properties.startTlsEnabled(hasUsername);

        apply(auth, startTls);

        log.info("Correo electronico ACTIVADO: servidor={}:{}, autenticacion={}, seguridad={}, remitente={} <{}>",
                host,
                text("spring.mail.port"),
                auth ? "si" : "no",
                startTls ? "STARTTLS obligatorio" : "ninguna",
                properties.fromName(),
                MailMasking.maskEmail(properties.from()));
    }

    /** Reglas de la configuracion; lanza IllegalStateException con la causa. */
    void validate(String host, boolean hasUsername, String password, boolean production) {
        if (properties.from().isEmpty()) {
            throw invalid("falta MAIL_FROM: el remitente es obligatorio y debe ser una direccion verificada "
                    + "en el proveedor de correo.");
        }

        if (!isValidAddress(properties.from())) {
            throw invalid("MAIL_FROM no es una direccion de correo valida (se esperaba algo como "
                    + "nombre@dominio.com).");
        }

        if (host.isBlank()) {
            throw invalid("falta MAIL_HOST (servidor SMTP).");
        }

        if (hasUsername && password.isBlank()) {
            throw invalid("MAIL_USERNAME esta definido pero falta MAIL_PASSWORD.");
        }

        if (production && hasUsername && !properties.startTlsEnabled(true)) {
            throw invalid("en produccion no se permite enviar credenciales SMTP sin STARTTLS "
                    + "(quitar MAIL_STARTTLS=false).");
        }

        if (production && hasUsername && !properties.authenticationEnabled(true)) {
            throw invalid("en produccion hay usuario SMTP pero la autenticacion esta desactivada "
                    + "(quitar MAIL_AUTH=false).");
        }
    }

    /**
     * Los enlaces de los correos (verificacion, cambio de correo, pedidos) apuntan al frontend. En
     * produccion no pueden apuntar a localhost.
     */
    void validateFrontendUrl(boolean production, String frontendUrl) {
        String url = frontendUrl == null || frontendUrl.isBlank() ? "http://localhost:4200" : frontendUrl;

        if (production && url.matches("(?i)^https?://(localhost|127\\.0\\.0\\.1|\\[::1\\])(:\\d+)?(/.*)?$")) {
            throw invalid("en produccion APP_FRONTEND_URL no puede apuntar a localhost (" + url
                    + "): los enlaces de los correos no funcionarian.");
        }
    }

    private void apply(boolean auth, boolean startTls) {
        JavaMailSender sender = mailSender.getIfAvailable();

        if (!(sender instanceof JavaMailSenderImpl impl)) {
            return;
        }

        Properties javaMail = impl.getJavaMailProperties();
        javaMail.put("mail.smtp.auth", String.valueOf(auth));
        javaMail.put("mail.smtp.starttls.enable", String.valueOf(startTls));
        javaMail.put("mail.smtp.starttls.required", String.valueOf(startTls));
        if (startTls) {
            // Comprueba que el certificado del servidor corresponda al host.
            javaMail.put("mail.smtp.ssl.checkserveridentity", "true");
        }
        javaMail.put("mail.smtp.connectiontimeout", String.valueOf(properties.connectionTimeout().toMillis()));
        javaMail.put("mail.smtp.timeout", String.valueOf(properties.readTimeout().toMillis()));
        javaMail.put("mail.smtp.writetimeout", String.valueOf(properties.writeTimeout().toMillis()));
    }

    static boolean isValidAddress(String address) {
        if (address == null || address.isBlank() || !address.matches("^[^@\\s<>,;]+@[^@\\s<>,;]+$")) {
            return false;
        }
        try {
            new InternetAddress(address, true);
            return true;
        } catch (AddressException e) {
            return false;
        }
    }

    private String text(String key) {
        String value = environment.getProperty(key);
        return value == null ? "" : value.trim();
    }

    private static IllegalStateException invalid(String reason) {
        return new IllegalStateException("Configuracion de correo invalida: " + reason
                + " Ver docs/configuracion-correo.md (o poner MAIL_ENABLED=false).");
    }
}
