package com.utn.corralon.features.payment.mercadopago;

import com.utn.corralon.features.payment.mercadopago.MercadoPagoProperties.Credentials;

import java.util.List;

/** Configuraciones ficticias para las pruebas. */
final class MercadoPagoTestProperties {

    static final String COLLECTOR = "123456";

    private MercadoPagoTestProperties() {
    }

    static Credentials credentials(String token, String secret, String collector, String applicationId) {
        return new Credentials(token, secret, collector, applicationId, "https://example.test/retorno", "MLA",
                List.of("www.mercadopago.com.ar"));
    }

    static Credentials test() {
        return credentials("token-de-prueba", "secreto-de-prueba", COLLECTOR, "");
    }

    static Credentials production() {
        return credentials("token-productivo", "secreto-productivo", "999999", "");
    }

    static MercadoPagoProperties of(String mode, Credentials test, Credentials production) {
        return new MercadoPagoProperties(true, mode, test, production, null, null, null, null);
    }

    /** Apuntando a un servidor local que hace de Mercado Pago. */
    static MercadoPagoProperties stubbed(String mode, Credentials test, Credentials production, int port) {
        return new MercadoPagoProperties(true, mode, test, production, "http://127.0.0.1:" + port,
                "http://127.0.0.1:" + port + "/users/me", null, null);
    }
}
