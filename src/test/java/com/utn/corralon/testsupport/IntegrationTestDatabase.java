package com.utn.corralon.testsupport;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Conexion de las pruebas de integracion a su base EXCLUSIVA.
 *
 * Las pruebas crean y borran el esquema (ddl-auto=create-drop), asi que una
 * conexion equivocada destruiria datos. Por eso, antes de que arranque Spring:
 *
 *  - la base solo puede ser local (127.0.0.1 / localhost);
 *  - nunca puede ser el puerto 3306 (MySQL80 del equipo) ni el 3307 (base de
 *    desarrollo);
 *  - el esquema tiene que terminar en "_test";
 *  - no se acepta el usuario root;
 *  - se abre una conexion real y se confirma puerto y esquema.
 *
 * Si algo falla se lanza una excepcion con la causa: las pruebas NUNCA se
 * saltean en silencio.
 *
 * Configuracion (variables de entorno o propiedades de sistema):
 *   IT_DB_URL       por defecto jdbc:mysql://127.0.0.1:3316/corralon_it_test
 *   IT_DB_USER      por defecto corralon_it
 *   IT_DB_PASSWORD  obligatoria; nunca se guarda en el repositorio
 */
public final class IntegrationTestDatabase {

    public static final String DEFAULT_URL = "jdbc:mysql://127.0.0.1:3316/corralon_it_test";
    public static final String DEFAULT_USER = "corralon_it";

    private static final Set<Integer> FORBIDDEN_PORTS = Set.of(3306, 3307);
    private static final Set<String> LOCAL_HOSTS = Set.of("127.0.0.1", "localhost");
    private static final Pattern URL = Pattern.compile("^jdbc:mysql://([^:/?]+):(\\d+)/([^/?]+)(\\?.*)?$");

    private static final String HOW_TO_START =
            "Arrancala con: scripts\\it-db.ps1 start (ver docs/pruebas-integracion.md).";

    private IntegrationTestDatabase() {
    }

    public record Settings(String url, String user, String password) {
    }

    /** Lee la configuracion, la valida y confirma que la base responde. */
    public static Settings resolve() {
        Settings settings = new Settings(
                setting("IT_DB_URL", DEFAULT_URL),
                setting("IT_DB_USER", DEFAULT_USER),
                setting("IT_DB_PASSWORD", null));

        validate(settings.url(), settings.user(), settings.password());
        verifyConnection(settings);

        return settings;
    }

    /** Reglas de seguridad, sin conectarse a nada. */
    public static void validate(String url, String user, String password) {
        Matcher matcher = URL.matcher(url == null ? "" : url.trim());

        if (!matcher.matches()) {
            throw refuse("la URL no tiene el formato jdbc:mysql://host:puerto/esquema: " + url);
        }

        String host = matcher.group(1).toLowerCase(Locale.ROOT);
        int port = Integer.parseInt(matcher.group(2));
        String schema = matcher.group(3);

        if (!LOCAL_HOSTS.contains(host)) {
            throw refuse("el host '" + host + "' no es local (solo 127.0.0.1 o localhost).");
        }

        if (FORBIDDEN_PORTS.contains(port)) {
            throw refuse("el puerto " + port + " es el de MySQL80 o el de la base de desarrollo.");
        }

        if (!schema.endsWith("_test")) {
            throw refuse("el esquema '" + schema + "' no termina en _test.");
        }

        if (user == null || user.isBlank() || "root".equalsIgnoreCase(user.trim())) {
            throw refuse("el usuario no puede ser root ni estar vacio; usa el usuario exclusivo de tests.");
        }

        if (password == null || password.isBlank()) {
            throw new IllegalStateException(
                    "Falta IT_DB_PASSWORD: la contrasena del usuario de la base exclusiva de integracion. "
                            + HOW_TO_START);
        }
    }

    private static void verifyConnection(Settings settings) {
        Matcher matcher = URL.matcher(settings.url().trim());
        matcher.matches();

        int expectedPort = Integer.parseInt(matcher.group(2));
        String expectedSchema = matcher.group(3);

        try (Connection connection = DriverManager.getConnection(
                settings.url(), settings.user(), settings.password());
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT @@port, DATABASE()")) {

            result.next();

            if (result.getInt(1) != expectedPort || !expectedSchema.equals(result.getString(2))) {
                throw refuse("el servidor respondio puerto " + result.getInt(1) + " y esquema "
                        + result.getString(2) + ", distinto de lo configurado.");
            }
        } catch (SQLException e) {
            throw new IllegalStateException(
                    "La base exclusiva de integracion no esta disponible (" + settings.url() + "): "
                            + e.getMessage() + ". " + HOW_TO_START, e);
        }
    }

    private static IllegalStateException refuse(String reason) {
        return new IllegalStateException(
                "Las pruebas de integracion se niegan a conectarse: " + reason
                        + " Solo se admite la base exclusiva (127.0.0.1:3316, esquema *_test).");
    }

    private static String setting(String name, String fallback) {
        String value = System.getenv(name);

        if (value == null || value.isBlank()) {
            value = System.getProperty(name);
        }

        return value == null || value.isBlank() ? fallback : value;
    }
}
