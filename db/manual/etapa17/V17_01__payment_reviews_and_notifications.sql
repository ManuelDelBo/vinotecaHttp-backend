-- ============================================================================
-- Etapa 17 - Confirmacion manual de transferencias y avisos internos
-- Archivo : V17_01__payment_reviews_and_notifications.sql
-- Tipo    : Una columna NULL en notifications y una tabla nueva. No modifica filas. Ejecutar una sola vez.
-- ============================================================================

ALTER TABLE notifications
    ADD COLUMN order_id BIGINT NULL,
    ADD CONSTRAINT fk_notifications_order FOREIGN KEY (order_id) REFERENCES orders (id),
    ADD CONSTRAINT uk_notifications_user_type_order UNIQUE (user_id, type, order_id);

CREATE TABLE payment_reviews (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    payment_id       BIGINT       NOT NULL,
    decision         VARCHAR(16)  NOT NULL,
    reason           VARCHAR(255) NULL,
    reviewer_user_id BIGINT       NOT NULL,
    reviewer_name    VARCHAR(255) NOT NULL,
    reviewed_at      DATETIME(6)  NOT NULL,
    declared_at      DATETIME(6)  NULL,
    PRIMARY KEY (id),
    KEY idx_payment_reviews_payment (payment_id),
    CONSTRAINT fk_payment_reviews_payment FOREIGN KEY (payment_id) REFERENCES payments (id),
    CONSTRAINT chk_payment_reviews_decision CHECK (decision IN ('CONFIRMED', 'REJECTED')),
    CONSTRAINT chk_payment_reviews_reason CHECK (decision <> 'REJECTED' OR CHAR_LENGTH(TRIM(COALESCE(reason, ''))) > 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
