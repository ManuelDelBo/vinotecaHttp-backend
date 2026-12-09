package com.utn.corralon.features.payment.mercadopago;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;

/**
 * Mercado Pago Checkout Pro (prefijo app.mercadopago). Apagado por defecto y solo en modo Sandbox: no existe ninguna
 * propiedad de produccion. El token vive solo en el backend y {@link #toString()} no muestra secretos.
 *
 * @param baseUrl servidor de la API; no se lee de variables de entorno porque recibe el token
 */
@ConfigurationProperties(prefix = "app.mercadopago")
public record MercadoPagoProperties(boolean enabled, String mode, String accessTokenTest, String webhookSecretTest,
                                    String collectorId, String returnUrl, String baseUrl,
                                    Duration connectTimeout, Duration readTimeout) {

    public MercadoPagoProperties {
        mode = clean(mode).isEmpty() ? "test" : clean(mode);
        accessTokenTest = clean(accessTokenTest);
        webhookSecretTest = clean(webhookSecretTest);
        collectorId = clean(collectorId);
        returnUrl = clean(returnUrl);
        baseUrl = clean(baseUrl).isEmpty() ? "https://api.mercadopago.com" : clean(baseUrl).replaceAll("/+$", "");
        connectTimeout = connectTimeout == null ? Duration.ofSeconds(3) : connectTimeout;
        readTimeout = readTimeout == null ? Duration.ofSeconds(10) : readTimeout;
    }

    /**
     * Que impide crear orders, o null si esta todo. El secreto del webhook se exige en {@link #webhookProblem()}; la URL de
     * avisos no se envia: con Orders API se configura en el panel de Mercado Pago.
     */
    public String problem() {
        if (!enabled) {
            return "MERCADOPAGO_ENABLED";
        }
        if (!"test".equals(mode)) {
            return "MERCADOPAGO_MODE";
        }
        if (accessTokenTest.isEmpty()) {
            return "MERCADOPAGO_ACCESS_TOKEN_TEST";
        }
        if (!collectorId.matches("\\d{1,20}")) {
            return "MERCADOPAGO_COLLECTOR_ID";
        }
        return isPublicHttps(returnUrl) ? null : "MERCADOPAGO_RETURN_URL";
    }

    /** Que impide consultar o cancelar orders (webhooks, conciliacion), o null. No exige URL de retorno ni secreto. */
    public String queryProblem() {
        if (!enabled) {
            return "MERCADOPAGO_ENABLED";
        }
        if (!"test".equals(mode)) {
            return "MERCADOPAGO_MODE";
        }
        if (accessTokenTest.isEmpty()) {
            return "MERCADOPAGO_ACCESS_TOKEN_TEST";
        }
        return collectorId.matches("\\d{1,20}") ? null : "MERCADOPAGO_COLLECTOR_ID";
    }

    /** Que impide recibir webhooks, o null: lo anterior mas el secreto de la firma. */
    public String webhookProblem() {
        String problem = queryProblem();
        if (problem != null) {
            return problem;
        }
        return webhookSecretTest.isEmpty() ? "MERCADOPAGO_WEBHOOK_SECRET_TEST" : null;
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
        return "MercadoPagoProperties[enabled=" + enabled + ", mode=" + mode + ", accessTokenTest="
                + (accessTokenTest.isEmpty() ? "(sin configurar)" : "***") + ", webhookSecretTest="
                + (webhookSecretTest.isEmpty() ? "(sin configurar)" : "***") + "]";
    }
}
