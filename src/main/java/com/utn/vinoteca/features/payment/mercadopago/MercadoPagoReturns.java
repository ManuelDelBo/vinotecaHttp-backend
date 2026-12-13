package com.utn.vinoteca.features.payment.mercadopago;

import java.util.Objects;
import java.util.Set;

/** Devoluciones y contracargos de un cobro: con cualquiera de ellos ya no se puede aceptar como pago. */
final class MercadoPagoReturns {

    /** Un reembolso que no llego a hacerse no cambia nada. */
    private static final Set<String> NOT_DONE = Set.of("failed", "rejected", "canceled", "cancelled");

    static final Set<String> IN_PROGRESS = Set.of("processing", "pending", "in_process", "in_progress");

    private MercadoPagoReturns() {
    }

    static boolean counts(String adjustmentStatus) {
        return adjustmentStatus == null || !NOT_DONE.contains(adjustmentStatus);
    }

    static boolean partiallyRefunded(String statusDetail) {
        return statusDetail != null && statusDetail.contains("refunded");
    }

    /** Segun lo que informa Mercado Pago ahora. */
    static boolean returnedOrDisputed(MercadoPagoClient.RemoteOrder remote, String mpPaymentId) {
        return java.util.stream.Stream.concat(remote.refunds().stream(), remote.chargebacks().stream())
                .filter(a -> a.paymentId() == null || Objects.equals(a.paymentId(), mpPaymentId))
                .anyMatch(a -> counts(a.status()))
                || partiallyRefunded(remote.statusDetail())
                || remote.payments().stream()
                .anyMatch(p -> Objects.equals(p.id(), mpPaymentId) && partiallyRefunded(p.statusDetail()));
    }
}
