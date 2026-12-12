package com.utn.corralon.config;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;

/**
 * Formato de importes para lo que el cliente lee fuera de la pantalla (correos y comprobante PDF): pesos con el
 * formato es-AR, por ejemplo {@code $ 1.234,50}. Un solo lugar evita que un mismo importe se vea distinto en el correo
 * y en el comprobante.
 * <p>
 * No es el formato de las integraciones de pago: Mercado Pago y el motor de precios redondean y envian importes con
 * sus propias reglas.
 */
public final class MoneyFormat {

    private static final Locale ES_AR = Locale.of("es", "AR");

    private MoneyFormat() {
    }

    /** Formatea un importe no nulo; cada llamador decide que mostrar cuando falta el dato. */
    public static String ars(BigDecimal amount) {
        // es-AR separa el simbolo con un espacio "no separable" (U+00A0); se cambia por uno comun para que el
        // texto se pueda copiar y buscar sin sorpresas.
        return NumberFormat.getCurrencyInstance(ES_AR).format(amount).replace('\u00A0', ' ');
    }
}
