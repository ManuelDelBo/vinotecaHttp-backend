-- ============================================================================
-- Etapa 18 - Cancelaciones del personal en el historial de pagos
-- Archivo : V18_01__payment_review_cancellations.sql
-- Tipo    : Reemplaza dos restricciones de payment_reviews y agrega un indice. No modifica filas. Una sola sentencia.
-- ============================================================================

ALTER TABLE payment_reviews
    DROP CHECK chk_payment_reviews_decision,
    DROP CHECK chk_payment_reviews_reason,
    ADD CONSTRAINT chk_payment_reviews_event CHECK (decision IN ('CONFIRMED', 'REJECTED', 'CANCELLED')),
    ADD CONSTRAINT chk_payment_reviews_motive
        CHECK (decision = 'CONFIRMED' OR CHAR_LENGTH(TRIM(COALESCE(reason, ''))) > 0),
    -- Un solo registro de cancelacion por pago.
    ADD UNIQUE KEY uk_payment_reviews_cancellation ((CASE WHEN decision = 'CANCELLED' THEN payment_id END));
