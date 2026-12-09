package com.utn.corralon.features.notifications.enums;

public enum NotificationType {
    USER_REGISTRATION,
    PASSWORD_CHANGED,
    ORDER_CREATED,
    ORDER_CONFIRMED,
    ORDER_PREPARING,
    ORDER_COMPLETED,
    ORDER_CANCELLED,
    NEW_PROMOTION,
    ORDER_EXPIRED,
    TRANSFER_DECLARED,
    /** Sin uso: la aprobacion avisa con PURCHASE_CONFIRMED. Se conserva porque V19 ya lo incluye. */
    PAYMENT_APPROVED,
    PAYMENT_REJECTED,
    PURCHASE_CONFIRMED,
    /** Alerta interna de pagos (Mercado Pago): aprobaciones tardias, contracargos, reembolsos. Solo para el personal. */
    PAYMENT_ALERT;

    /** Aviso interno del personal (campanita de Gestion): nunca se le muestra a un cliente. */
    public static final NotificationType STAFF_ONLY = ORDER_CONFIRMED;

    /** Todos los tipos internos: ninguno se le muestra a un cliente. */
    public static final java.util.List<NotificationType> STAFF_TYPES = java.util.List.of(ORDER_CONFIRMED, PAYMENT_ALERT);

    /** Titulo que ve el cliente. */
    public String title() {
        return switch (this) {
            case USER_REGISTRATION -> "¡Bienvenido a nuestra vinoteca!";
            case PASSWORD_CHANGED -> "Tu contraseña fue modificada";
            case ORDER_CREATED -> "¡Recibimos tu pedido!";
            case PURCHASE_CONFIRMED -> "¡Tu compra fue confirmada!";
            case ORDER_CANCELLED -> "Tu pedido fue cancelado";
            case ORDER_EXPIRED -> "El plazo de pago de tu pedido venció";
            case TRANSFER_DECLARED -> "Recibimos tu aviso de transferencia";
            case PAYMENT_APPROVED -> "¡Tu pago fue aprobado!";
            case PAYMENT_REJECTED -> "No pudimos confirmar tu pago";
            case NEW_PROMOTION -> "Nueva promoción";
            case ORDER_CONFIRMED, ORDER_PREPARING, ORDER_COMPLETED -> "Novedades de tu pedido";
            case PAYMENT_ALERT -> "Alerta de pago";
        };
    }
}
