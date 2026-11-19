package com.utn.corralon.integration;

import org.junit.jupiter.api.Test;

/**
 * Verifica que el contexto completo de la aplicacion arranca.
 *
 * Antes este test usaba el datasource de application.yaml / .env, es decir, la
 * base de desarrollo. Ahora usa la base exclusiva de integracion (ver
 * AbstractMySqlIntegrationTest), donde SecurityDataInitializer puede escribir
 * roles y permisos sin riesgo.
 */
class ApplicationContextIntegrationTest extends AbstractMySqlIntegrationTest {

    @Test
    void contextLoads() {
    }
}
