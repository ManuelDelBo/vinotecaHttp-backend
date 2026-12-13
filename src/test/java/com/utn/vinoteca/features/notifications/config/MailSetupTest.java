package com.utn.vinoteca.features.notifications.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mock.env.MockEnvironment;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Validacion y aplicacion de la configuracion de correo (Brevo y MailHog), sin red ni base. */
class MailSetupTest {

    private static final Duration FIVE = Duration.ofSeconds(5);

    private static MailProperties properties(boolean enabled, String from, String auth, String starttls) {
        return new MailProperties(enabled, from, "Vinoteca", auth, starttls, FIVE, Duration.ofSeconds(10),
                Duration.ofSeconds(10), false);
    }

    private static MockEnvironment environment(String host, String port, String username, String password) {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("spring.mail.host", host)
                .withProperty("spring.mail.port", port);
        if (username != null) {
            environment.withProperty("spring.mail.username", username);
        }
        if (password != null) {
            environment.withProperty("spring.mail.password", password);
        }
        return environment;
    }

    private static MailSetup setup(MailProperties properties, MockEnvironment environment, JavaMailSender sender) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory(Map.of("javaMailSender", sender));
        return new MailSetup(properties, environment, beans.getBeanProvider(JavaMailSender.class));
    }

    // ------------------------------------------------------------- desactivado

    @Test
    void disabledMail_isNotValidated_andNothingIsConfigured() {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        // Remitente vacio y sin host: no importa mientras este desactivado.
        MailSetup setup = setup(properties(false, "", "", ""), environment("", "25", null, null), sender);

        assertThatCode(setup::validateAndConfigure).doesNotThrowAnyException();
        assertThat(sender.getJavaMailProperties()).doesNotContainKey("mail.smtp.auth");
    }

    // ------------------------------------------------------------- remitente

    @Test
    void enabledMail_withoutSender_failsAtStartup_withAClearReason() {
        MailSetup setup = setup(properties(true, "", "", ""),
                environment("localhost", "1025", null, null), new JavaMailSenderImpl());

        assertThatThrownBy(setup::validateAndConfigure)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MAIL_FROM")
                .hasMessageContaining("docs/configuracion-correo.md");
    }

    @Test
    void aPlaceholderThatIsNotAnAddress_isRejected() {
        MailSetup setup = setup(properties(true, "mi_correo_verificado", "", ""),
                environment("localhost", "1025", null, null), new JavaMailSenderImpl());

        assertThatThrownBy(setup::validateAndConfigure)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no es una direccion");
    }

    // ------------------------------------------------------------- MailHog

    @Test
    void mailHog_noUsername_meansNoAuthenticationAndNoTls() {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        MailSetup setup = setup(properties(true, "tienda@vinoteca.local", "", ""),
                environment("localhost", "1025", null, null), sender);

        setup.validateAndConfigure();

        assertThat(sender.getJavaMailProperties())
                .containsEntry("mail.smtp.auth", "false")
                .containsEntry("mail.smtp.starttls.enable", "false")
                .containsEntry("mail.smtp.starttls.required", "false")
                .containsEntry("mail.smtp.connectiontimeout", "5000")
                .containsEntry("mail.smtp.timeout", "10000")
                .containsEntry("mail.smtp.writetimeout", "10000");
    }

    // ------------------------------------------------------------- Brevo

    @Test
    void brevo_withUsername_meansAuthenticationAndMandatoryStartTls() {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        MailSetup setup = setup(properties(true, "tienda@gmail.com", "", ""),
                environment("smtp-relay.brevo.com", "587", "login@smtp-brevo.com", "clave"), sender);

        setup.validateAndConfigure();

        assertThat(sender.getJavaMailProperties())
                .containsEntry("mail.smtp.auth", "true")
                .containsEntry("mail.smtp.starttls.enable", "true")
                .containsEntry("mail.smtp.starttls.required", "true")
                .containsEntry("mail.smtp.ssl.checkserveridentity", "true");
    }

    @Test
    void aUsernameWithoutPassword_isRejected() {
        MailSetup setup = setup(properties(true, "tienda@gmail.com", "", ""),
                environment("smtp-relay.brevo.com", "587", "login@smtp-brevo.com", ""), new JavaMailSenderImpl());

        assertThatThrownBy(setup::validateAndConfigure)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MAIL_PASSWORD");
    }

    @Test
    void explicitSettings_overrideTheAutomaticOnes_outsideProduction() {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        MailSetup setup = setup(properties(true, "tienda@gmail.com", "true", "false"),
                environment("localhost", "1025", "u", "p"), sender);

        setup.validateAndConfigure();

        assertThat(sender.getJavaMailProperties())
                .containsEntry("mail.smtp.auth", "true")
                .containsEntry("mail.smtp.starttls.enable", "false");
    }

    // ------------------------------------------------------------- produccion

    @Test
    void inProduction_credentialsWithoutStartTls_areRejected() {
        MockEnvironment environment = environment("smtp-relay.brevo.com", "587", "login@smtp-brevo.com", "clave");
        environment.setActiveProfiles("prod");
        MailSetup setup = setup(properties(true, "tienda@gmail.com", "", "false"), environment, new JavaMailSenderImpl());

        assertThatThrownBy(setup::validateAndConfigure)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("STARTTLS");
    }

    @Test
    void inProduction_brevoWithTheDefaults_isAccepted() {
        MockEnvironment environment = environment("smtp-relay.brevo.com", "587", "login@smtp-brevo.com", "clave");
        environment.setActiveProfiles("prod");
        environment.setProperty("app.frontend-url", "https://vinoteca.ejemplo.com");
        MailSetup setup = setup(properties(true, "tienda@gmail.com", "", ""), environment, new JavaMailSenderImpl());

        assertThatCode(setup::validateAndConfigure).doesNotThrowAnyException();
    }

    @Test
    void inProduction_theEmailLinksCannotPointToLocalhost() {
        for (String url : new String[]{null, "", "http://localhost:4200", "http://127.0.0.1:4200/", "https://LOCALHOST"}) {
            MockEnvironment environment = environment("smtp-relay.brevo.com", "587", "login@smtp-brevo.com", "clave");
            environment.setActiveProfiles("prod");
            if (url != null) {
                environment.setProperty("app.frontend-url", url);
            }
            MailSetup setup = setup(properties(true, "tienda@gmail.com", "", ""), environment, new JavaMailSenderImpl());

            assertThatThrownBy(setup::validateAndConfigure)
                    .as("url=%s", url)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("APP_FRONTEND_URL");
        }
    }

    @Test
    void outsideProduction_localhostLinksAreFine() {
        MockEnvironment environment = environment("localhost", "1025", null, null);
        environment.setProperty("app.frontend-url", "http://localhost:4200");
        MailSetup setup = setup(properties(true, "tienda@vinoteca.local", "", ""), environment, new JavaMailSenderImpl());

        assertThatCode(setup::validateAndConfigure).doesNotThrowAnyException();
    }

    // ------------------------------------------------------------- propiedades

    @Test
    void blankSettings_fallBackToSafeDefaults() {
        MailProperties blank = new MailProperties(false, null, null, null, null, null, null, null, false);

        assertThat(blank.from()).isEmpty();
        assertThat(blank.fromName()).isEqualTo("Vinoteca");
        assertThat(blank.connectionTimeout()).isEqualTo(FIVE);
        assertThat(blank.promotionsEnabled()).isFalse();
        assertThat(blank.authenticationEnabled(true)).isTrue();
        assertThat(blank.authenticationEnabled(false)).isFalse();
        assertThat(blank.startTlsEnabled(true)).isTrue();
    }

    @Test
    void validAddresses_areAcceptedAndMalformedOnesRejected() {
        assertThat(MailSetup.isValidAddress("ana.perez+tienda@dominio.com.ar")).isTrue();
        assertThat(MailSetup.isValidAddress("sin-arroba")).isFalse();
        assertThat(MailSetup.isValidAddress("dos@@arrobas.com")).isFalse();
        assertThat(MailSetup.isValidAddress("con espacio@dominio.com")).isFalse();
        assertThat(MailSetup.isValidAddress("<a@b.com>")).isFalse();
        assertThat(MailSetup.isValidAddress(null)).isFalse();
    }
}
