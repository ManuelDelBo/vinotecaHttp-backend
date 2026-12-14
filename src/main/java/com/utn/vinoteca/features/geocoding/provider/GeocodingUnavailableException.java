package com.utn.vinoteca.features.geocoding.provider;

/**
 * El proveedor no pudo responder. No lleva causa ni datos del pedido a proposito: las excepciones de red incluyen la URL,
 * que contiene la clave y la direccion buscada.
 */
public class GeocodingUnavailableException extends RuntimeException {

    public enum Reason {
        NOT_CONFIGURED("La búsqueda de direcciones no está disponible. Podés cargar la dirección a mano."),
        REJECTED_KEY("La búsqueda de direcciones no está disponible. Podés cargar la dirección a mano."),
        QUOTA_EXCEEDED("Se alcanzó el límite de búsquedas. Probá más tarde o cargá la dirección a mano."),
        TIMEOUT("El servicio de mapas tardó demasiado. Probá de nuevo o cargá la dirección a mano."),
        CONNECTION("No se pudo conectar con el servicio de mapas. Podés cargar la dirección a mano."),
        BAD_RESPONSE("El servicio de mapas respondió algo inesperado. Podés cargar la dirección a mano.");

        private final String message;

        Reason(String message) {
            this.message = message;
        }
    }

    private final Reason reason;

    public GeocodingUnavailableException(Reason reason) {
        super(reason.message);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
