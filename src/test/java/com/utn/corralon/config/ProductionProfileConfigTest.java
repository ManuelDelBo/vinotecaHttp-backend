package com.utn.corralon.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * La documentacion de la API (Swagger UI / OpenAPI) solo esta habilitada en
 * desarrollo: el perfil "prod" la desactiva. Se comprueba la configuracion real
 * (application.yaml + application-prod.yaml) sin arrancar la aplicacion ni usar
 * ninguna base de datos.
 */
class ProductionProfileConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer());

    @Test
    void prodProfile_disablesSwaggerUiAndApiDocs() {
        runner.withPropertyValues("spring.profiles.active=prod").run(context -> {
            assertThat(context.getEnvironment().getProperty("springdoc.api-docs.enabled")).isEqualTo("false");
            assertThat(context.getEnvironment().getProperty("springdoc.swagger-ui.enabled")).isEqualTo("false");
        });
    }

    @Test
    void withoutProfile_localDevelopmentKeepsTheDocumentation() {
        runner.run(context -> {
            assertThat(context.getEnvironment().getProperty("springdoc.api-docs.enabled")).isNotEqualTo("false");
            assertThat(context.getEnvironment().getProperty("springdoc.swagger-ui.enabled")).isNotEqualTo("false");
            assertThat(context.getEnvironment().getProperty("springdoc.swagger-ui.path")).isEqualTo("/swagger-ui.html");
        });
    }

    @Test
    void forwardedHeadersAreNotTrustedUnlessConfigured() {
        // Sin proxy confiable, X-Forwarded-For no puede falsificar la IP del limite de intentos.
        runner.run(context ->
                assertThat(context.getEnvironment().getProperty("server.forward-headers-strategy")).isEqualTo("none"));
    }
}
