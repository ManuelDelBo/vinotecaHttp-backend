package com.utn.vinoteca.testsupport;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Las reglas que impiden que las pruebas toquen una base que no es la exclusiva. */
class IntegrationTestDatabaseTest {

    private static final String USER = "vinoteca_it";
    private static final String PASSWORD = "x";

    @Test
    void acceptsTheExclusiveDatabase() {
        assertThatCode(() -> IntegrationTestDatabase.validate(
                IntegrationTestDatabase.DEFAULT_URL, USER, PASSWORD)).doesNotThrowAnyException();
        assertThatCode(() -> IntegrationTestDatabase.validate(
                "jdbc:mysql://localhost:3316/otra_test?useSSL=false", USER, PASSWORD)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "jdbc:mysql://127.0.0.1:3306/vinoteca_it_test",
            "jdbc:mysql://127.0.0.1:3307/vinoteca_it_test",
            "jdbc:mysql://localhost:3307/vinoteca_it_test?x=1"
    })
    void refusesTheMySql80AndDevelopmentPorts(String url) {
        assertThatThrownBy(() -> IntegrationTestDatabase.validate(url, USER, PASSWORD))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("puerto");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "jdbc:mysql://127.0.0.1:3316/corralon_db",
            "jdbc:mysql://127.0.0.1:3316/vinoteca_it_test_backup",
            "jdbc:mysql://127.0.0.1:3316/test"
    })
    void refusesSchemasThatDoNotEndInTest(String url) {
        assertThatThrownBy(() -> IntegrationTestDatabase.validate(url, USER, PASSWORD))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("_test");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "jdbc:mysql://192.168.1.10:3316/vinoteca_it_test",
            "jdbc:mysql://db.ejemplo.com:3316/vinoteca_it_test"
    })
    void refusesRemoteHosts(String url) {
        assertThatThrownBy(() -> IntegrationTestDatabase.validate(url, USER, PASSWORD))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no es local");
    }

    @Test
    void refusesRootAndMissingCredentials() {
        String url = IntegrationTestDatabase.DEFAULT_URL;

        assertThatThrownBy(() -> IntegrationTestDatabase.validate(url, "root", PASSWORD))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> IntegrationTestDatabase.validate(url, USER, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("IT_DB_PASSWORD");
    }

    @Test
    void refusesMalformedUrls() {
        assertThatThrownBy(() -> IntegrationTestDatabase.validate("postgres://x", USER, PASSWORD))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> IntegrationTestDatabase.validate(null, USER, PASSWORD))
                .isInstanceOf(IllegalStateException.class);
    }
}
