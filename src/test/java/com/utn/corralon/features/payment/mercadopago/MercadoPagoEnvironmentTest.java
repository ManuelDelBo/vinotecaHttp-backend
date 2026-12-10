package com.utn.corralon.features.payment.mercadopago;

import com.utn.corralon.features.payment.mercadopago.MercadoPagoProperties.Credentials;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.util.HashMap;
import java.util.Map;

import static com.utn.corralon.features.payment.mercadopago.MercadoPagoTestProperties.of;
import static com.utn.corralon.features.payment.mercadopago.MercadoPagoTestProperties.production;
import static com.utn.corralon.features.payment.mercadopago.MercadoPagoTestProperties.test;
import static org.assertj.core.api.Assertions.assertThat;

/** Separacion entre test y production: no hay forma de usar un entorno por accidente. */
class MercadoPagoEnvironmentTest {

    private static final Credentials NONE = Credentials.EMPTY;

    @Test
    void eachModeUsesOnlyItsOwnCredentials() {
        assertThat(of("test", test(), production()).active()).isEqualTo(test());
        assertThat(of("production", test(), production()).active()).isEqualTo(production());
        assertThat(of(null, test(), production()).active()).isEqualTo(test());
    }

    @Test
    void anUnknownMode_usesNeither() {
        for (String mode : new String[]{"prod", "PRODUCTION", "Test", "sandbox"}) {
            MercadoPagoProperties properties = of(mode, test(), production());

            assertThat(properties.active()).isEqualTo(NONE);
            assertThat(properties.problem()).isEqualTo("MERCADOPAGO_MODE");
            assertThat(properties.webhookProblem()).isEqualTo("MERCADOPAGO_MODE");
        }
    }

    @Test
    void productionNeverFallsBackToSandbox() {
        assertThat(of("production", test(), NONE).problem()).isEqualTo("MERCADOPAGO_ACCESS_TOKEN_PRODUCTION");
        assertThat(of("test", NONE, production()).problem()).isEqualTo("MERCADOPAGO_ACCESS_TOKEN_TEST");
    }

    @Test
    void productionRejectsSecretsCopiedFromSandbox() {
        Credentials copiedToken = MercadoPagoTestProperties.credentials("token-de-prueba", "otro", "999999", "");
        Credentials copiedSecret = MercadoPagoTestProperties.credentials("otro", "secreto-de-prueba", "999999", "");

        assertThat(of("production", test(), copiedToken).problem())
                .isEqualTo("MERCADOPAGO_ACCESS_TOKEN_PRODUCTION");
        assertThat(of("production", test(), copiedSecret).webhookProblem())
                .isEqualTo("MERCADOPAGO_WEBHOOK_SECRET_PRODUCTION");
    }

    @Test
    void incompleteConfigurationIsRejected() {
        Credentials noCollector = MercadoPagoTestProperties.credentials("t", "s", "", "");
        Credentials noSecret = MercadoPagoTestProperties.credentials("t", "", "1", "");
        Credentials noReturn = new Credentials("t", "s", "1", "", "http://localhost", "MLA", java.util.List.of("a.b"));
        Credentials noHosts = new Credentials("t", "s", "1", "", "https://a.test", "MLA", java.util.List.of());
        Credentials noSite = new Credentials("t", "s", "1", "", "https://a.test", "", java.util.List.of("a.b"));

        assertThat(of("production", test(), noCollector).problem())
                .isEqualTo("MERCADOPAGO_COLLECTOR_ID_PRODUCTION");
        assertThat(of("production", test(), noSecret).webhookProblem())
                .isEqualTo("MERCADOPAGO_WEBHOOK_SECRET_PRODUCTION");
        assertThat(of("test", noReturn, NONE).problem()).isEqualTo("MERCADOPAGO_RETURN_URL_TEST");
        assertThat(of("test", noHosts, NONE).problem()).isEqualTo("MERCADOPAGO_CHECKOUT_HOSTS_TEST");
        assertThat(of("test", noSite, NONE).problem()).isEqualTo("MERCADOPAGO_SITE_ID_TEST");
    }

    @Test
    void secretsOfBothEnvironmentsStayOutOfTheText() {
        assertThat(of("test", test(), production()).toString())
                .doesNotContain("token-de-prueba", "secreto-de-prueba", "token-productivo", "secreto-productivo");
    }

    /** El application.yaml real: los nombres sin sufijo solo alimentan a test. */
    @Test
    void theRealYaml_neverSendsSandboxVariablesToProduction() throws Exception {
        Map<String, Object> variables = new HashMap<>();
        variables.put("MERCADOPAGO_ACCESS_TOKEN_TEST", "token-de-prueba");
        variables.put("MERCADOPAGO_WEBHOOK_SECRET_TEST", "secreto-de-prueba");
        variables.put("MERCADOPAGO_COLLECTOR_ID", "123456");
        variables.put("MERCADOPAGO_RETURN_URL", "https://example.test/retorno");

        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("variables", variables));
        new YamlPropertySourceLoader().load("yaml", new ClassPathResource("application.yaml"))
                .forEach(environment.getPropertySources()::addLast);
        org.springframework.boot.context.properties.source.ConfigurationPropertySources.attach(environment);

        MercadoPagoProperties bound = Binder.get(environment)
                .bind("app.mercadopago", MercadoPagoProperties.class).get();

        assertThat(bound.mode()).isEqualTo("test");
        assertThat(bound.test().collectorId()).isEqualTo("123456");
        assertThat(bound.test().returnUrl()).isEqualTo("https://example.test/retorno");
        assertThat(bound.test().siteId()).isEqualTo("MLA");
        assertThat(bound.test().checkoutHosts()).contains("sandbox.mercadopago.com.ar");
        assertThat(bound.production().accessToken()).isEmpty();
        assertThat(bound.production().webhookSecret()).isEmpty();
        assertThat(bound.production().collectorId()).isEmpty();
        assertThat(bound.production().returnUrl()).isEmpty();
        assertThat(bound.production().checkoutHosts()).containsExactly("www.mercadopago.com.ar");
    }
}
