package com.utn.vinoteca.features.notifications.service;

/** Enmascara direcciones de correo para los logs: nunca se registra la direccion completa. */
public final class MailMasking {

    private MailMasking() {
    }

    /** "ana.perez@gmail.com" -> "a***@gmail.com". */
    public static String maskEmail(String address) {
        if (address == null || address.isBlank()) {
            return "(vacio)";
        }

        int at = address.indexOf('@');

        if (at <= 0) {
            return "***";
        }

        return address.charAt(0) + "***" + address.substring(at);
    }
}
