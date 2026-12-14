package com.utn.vinoteca.features.payment.entity;

/** Origen de {@code payments.approved_at}. */
public enum ApprovalDateSource {
    /** Registrada en el momento de la aprobacion. */
    RECORDED,
    /** Pago anterior a la V12: se tomo created_at como fecha de referencia. No se registro originalmente. */
    RECOVERED_FROM_CREATED_AT
}
