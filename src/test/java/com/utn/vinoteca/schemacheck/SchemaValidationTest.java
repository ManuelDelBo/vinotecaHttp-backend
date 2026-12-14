package com.utn.vinoteca.schemacheck;

import com.utn.vinoteca.features.notifications.service.IEmailService;
import com.utn.vinoteca.testsupport.IntegrationTestDatabase;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Comprueba que las entidades actuales son compatibles con el esquema que dejan
 * los scripts de db/manual/etapa2, usando la MISMA configuracion que la
 * aplicacion real: spring.jpa.hibernate.ddl-auto=validate.
 *
 * El contexto de Spring solo arranca si Hibernate encuentra todas las tablas y
 * columnas con el tipo esperado, asi que "contextLoads" es la verificacion.
 *
 * No forma parte de ningun perfil de Maven: necesita un esquema ya preparado
 * (linea base + scripts V2). Se ejecuta con scripts/verify-schema.ps1, que lo
 * corre en la base exclusiva de pruebas (esquema vinoteca_it_schema_test) y
 * nunca en la de desarrollo: IntegrationTestDatabase aplica las mismas
 * negativas que el resto de las pruebas de integracion.
 */
@SpringBootTest(properties = {
        "spring.docker.compose.enabled=false",
        "spring.jpa.hibernate.ddl-auto=validate",
        "app.orders.expiration.enabled=false",
        "app.mercadopago.reconciliation.enabled=false",
        "app.inventory-snapshots.enabled=false",
        "app.mail.enabled=false",
        "app.cloudinary.cloud-name=pruebas-sin-red",
        "app.cloudinary.api-key=clave-ficticia",
        "app.cloudinary.api-secret=secreto-ficticio",
        // Nunca Geoapify real en las pruebas, aunque el .env local tenga la clave.
        "app.geocoding.api-key=",
        "app.geocoding.base-url=http://127.0.0.1:1",
        "app.storage.pending-retry.enabled=false",
        "jwt.secret=schema-validation-secret-key-only-for-tests-0123456789-abcdefghij",
        "jwt.expiration=3600000"
})
class SchemaValidationTest {

    private static final IntegrationTestDatabase.Settings DATABASE = IntegrationTestDatabase.resolve();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DATABASE::url);
        registry.add("spring.datasource.username", DATABASE::user);
        registry.add("spring.datasource.password", DATABASE::password);
    }

    @MockitoBean
    private IEmailService emailService;

    @Test
    void entitiesMatchTheMigratedSchema() {
        // Si el esquema no coincide, el contexto no arranca y este test falla.
    }
}
