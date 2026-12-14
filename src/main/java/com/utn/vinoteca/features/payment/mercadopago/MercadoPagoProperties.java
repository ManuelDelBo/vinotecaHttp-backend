package com.utn.vinoteca.features.payment.mercadopago;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Mercado Pago Checkout Pro (prefijo app.mercadopago). Apagado por defecto. Hay dos entornos con configuracion
 * separada, {@code test} y {@code production}, y solo se usa el que indica {@code mode}: nunca se completa uno con los
 * datos del otro. Los secretos viven solo en el backend y {@link #toString()} no los muestra.
 *
 * @param baseUrl     servidor de la API; no se lee de variables de entorno porque recibe el token
 * @param identityUrl consulta de identidad del vendedor; tampoco se lee de variables de entorno
 */
@ConfigurationProperties(prefix = "app.mercadopago")
public record MercadoPagoProperties(boolean enabled, String mode, Credentials test, Credentials production,
                                    String baseUrl, String identityUrl,
                                    Duration connectTimeout, Duration readTimeout) {

    public static final String TEST = "test";
    public static final String PRODUCTION = "production";

    /** Con Sandbox solo se informa un pagador de prueba: nunca el email de una persona. */
    private static final Pattern TEST_PAYER = Pattern.compile("[A-Za-z0-9._+-]{1,64}@testuser\\.com");

    /**
     * Configuracion de un entorno.
     *
     * @param applicationId opcional: si esta, las orders que informen otra aplicacion se rechazan
     * @param siteId        pais de la cuenta que cobra
     * @param checkoutHosts dominios exactos a los que se puede mandar al cliente a pagar
     * @param payerEmail    solo Sandbox y opcional: email de prueba ({@code @testuser.com}) que se informa como pagador
     */
    public record Credentials(String accessToken, String webhookSecret, String collectorId, String applicationId,
                              String returnUrl, String siteId, List<String> checkoutHosts, String payerEmail) {

        static final Credentials EMPTY = new Credentials(null, null, null, null, null, null, null);

        public Credentials(String accessToken, String webhookSecret, String collectorId, String applicationId,
                           String returnUrl, String siteId, List<String> checkoutHosts) {
            this(accessToken, webhookSecret, collectorId, applicationId, returnUrl, siteId, checkoutHosts, null);
        }

        @ConstructorBinding
        public Credentials {
            payerEmail = clean(payerEmail);
            accessToken = clean(accessToken);
            webhookSecret = clean(webhookSecret);
            collectorId = clean(collectorId);
            applicationId = clean(applicationId);
            returnUrl = clean(returnUrl);
            siteId = clean(siteId);
            checkoutHosts = checkoutHosts == null ? List.of() : checkoutHosts.stream()
                    .map(host -> clean(host).toLowerCase(Locale.ROOT))
                    .filter(host -> !host.isEmpty())
                    .toList();
        }

        @Override
        public String toString() {
            return "Credentials[accessToken=" + (accessToken.isEmpty() ? "(sin configurar)" : "***")
                    + ", webhookSecret=" + (webhookSecret.isEmpty() ? "(sin configurar)" : "***") + "]";
        }
    }

    public MercadoPagoProperties {
        // Sin indicar nada se usa Sandbox. A produccion solo se llega escribiendolo.
        mode = clean(mode).isEmpty() ? TEST : clean(mode);
        test = test == null ? Credentials.EMPTY : test;
        production = production == null ? Credentials.EMPTY : production;
        baseUrl = clean(baseUrl).isEmpty() ? "https://api.mercadopago.com" : clean(baseUrl).replaceAll("/+$", "");
        identityUrl = clean(identityUrl).isEmpty() ? "https://api.mercadolibre.com/users/me" : clean(identityUrl);
        connectTimeout = connectTimeout == null ? Duration.ofSeconds(3) : connectTimeout;
        readTimeout = readTimeout == null ? Duration.ofSeconds(10) : readTimeout;
    }

    /** El entorno activo; vacio si {@code mode} no es uno de los dos admitidos. */
    public Credentials active() {
        return switch (mode) {
            case TEST -> test;
            case PRODUCTION -> production;
            default -> Credentials.EMPTY;
        };
    }

    public boolean isTestMode() {
        return TEST.equals(mode);
    }

    /**
     * Que impide crear orders, o null si esta todo. El secreto del webhook se exige en {@link #webhookProblem()}; la URL de
     * avisos no se envia: con Orders API se configura en el panel de Mercado Pago.
     */
    public String problem() {
        String problem = queryProblem();
        if (problem != null) {
            return problem;
        }
        if (!isPublicHttps(active().returnUrl())) {
            return variable("MERCADOPAGO_RETURN_URL");
        }
        String payer = active().payerEmail();
        if (isTestMode() && !payer.isEmpty() && !TEST_PAYER.matcher(payer).matches()) {
            return variable("MERCADOPAGO_PAYER_EMAIL");
        }
        return active().checkoutHosts().isEmpty() ? variable("MERCADOPAGO_CHECKOUT_HOSTS") : null;
    }

    /** Que impide consultar o cancelar orders (webhooks, conciliacion), o null. No exige URL de retorno ni secreto. */
    public String queryProblem() {
        if (!enabled) {
            return "MERCADOPAGO_ENABLED";
        }
        if (!TEST.equals(mode) && !PRODUCTION.equals(mode)) {
            return "MERCADOPAGO_MODE";
        }
        Credentials credentials = active();
        if (credentials.accessToken().isEmpty() || reusesTest(credentials.accessToken(), test.accessToken())) {
            return variable("MERCADOPAGO_ACCESS_TOKEN");
        }
        if (!credentials.collectorId().matches("\\d{1,20}")) {
            return variable("MERCADOPAGO_COLLECTOR_ID");
        }
        return credentials.siteId().isEmpty() ? variable("MERCADOPAGO_SITE_ID") : null;
    }

    /** Que impide recibir webhooks, o null: lo anterior mas el secreto de la firma. */
    public String webhookProblem() {
        String problem = queryProblem();
        if (problem != null) {
            return problem;
        }
        String secret = active().webhookSecret();
        return secret.isEmpty() || reusesTest(secret, test.webhookSecret())
                ? variable("MERCADOPAGO_WEBHOOK_SECRET") : null;
    }

    /** En produccion no se aceptan secretos copiados de Sandbox. */
    private boolean reusesTest(String activeValue, String testValue) {
        return PRODUCTION.equals(mode) && activeValue.equals(testValue);
    }

    /** Nombre de la variable de entorno del entorno activo (nunca su valor). */
    private String variable(String prefix) {
        return prefix + "_" + mode.toUpperCase(Locale.ROOT);
    }

    /** La URL de retorno tiene que ser https y publica. */
    private static boolean isPublicHttps(String url) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            return "https".equals(uri.getScheme()) && host != null && !host.equals("localhost")
                    && !host.startsWith("127.");
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    @Override
    public String toString() {
        return "MercadoPagoProperties[enabled=" + enabled + ", mode=" + mode + ", test=" + test
                + ", production=" + production + "]";
    }
}
