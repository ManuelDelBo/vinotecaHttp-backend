package com.utn.corralon.features.payment.service;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.UUID;

/** Enlace de WhatsApp para enviar el comprobante: lleva solo el numero de pedido y el importe. */
public final class TransferMessage {

    private TransferMessage() {
    }

    /** El mismo numero corto que ven el cliente en la web y en los correos. */
    public static String orderNumber(UUID orderId) {
        return "#" + orderId.toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }

    /** Con 10 digitos se asume un celular argentino: wa.me necesita el codigo de pais y el 9. */
    static String international(String digits) {
        return digits.length() == 10 ? "549" + digits : digits;
    }

    static String whatsappUrl(String phone, UUID orderId, BigDecimal amount) {
        String money = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.of("es", "AR")))
                .format(amount);
        String text = "Hola, te envío el comprobante de la transferencia del pedido " + orderNumber(orderId)
                + " por $" + money + ".";

        return "https://wa.me/" + international(phone) + "?text="
                + URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
