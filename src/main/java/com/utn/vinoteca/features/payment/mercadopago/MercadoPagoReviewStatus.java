package com.utn.vinoteca.features.payment.mercadopago;

import com.utn.vinoteca.features.order.dto.PaymentReviewState;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Que pedidos tienen un cobro en revision, para informarselo al cliente. */
@Component
@RequiredArgsConstructor
public class MercadoPagoReviewStatus {

    private final MercadoPagoTransactionRepository transactions;

    public Map<UUID, PaymentReviewState> of(Collection<UUID> orderIds) {
        Map<UUID, PaymentReviewState> states = new HashMap<>();
        if (orderIds.isEmpty()) {
            return states;
        }
        for (Object[] row : transactions.findUnderReview(orderIds)) {
            PaymentReviewState state = MercadoPagoMismatch.isUnverified((String) row[1])
                    ? PaymentReviewState.VERIFYING : PaymentReviewState.RECEIVED;
            // Con un cobro validado alcanza para decir que se recibio el pago.
            states.merge((UUID) row[0], state, (a, b) -> a == PaymentReviewState.RECEIVED ? a : b);
        }
        return states;
    }
}
