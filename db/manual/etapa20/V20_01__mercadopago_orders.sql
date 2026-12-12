-- Etapa 20 - Mercado Pago Checkout Pro (Orders API)
-- Tipo: crea cuatro tablas y agrega un tipo de notificacion. No modifica filas existentes.

SET NAMES utf8mb4;

CREATE TABLE mp_orders (
    id                 BIGINT        NOT NULL AUTO_INCREMENT,
    external_id        BINARY(16)    NOT NULL,   -- tambien es la clave de idempotencia
    payment_id         BIGINT        NOT NULL,
    status             VARCHAR(16)   NOT NULL,   -- estado local del pedido de la order
    amount             DECIMAL(19,2) NOT NULL,
    currency           VARCHAR(3)    NOT NULL,
    external_reference VARCHAR(64)   NOT NULL,
    mp_order_id        VARCHAR(64)   NULL,
    checkout_url       VARCHAR(500)  NULL,
    mp_status          VARCHAR(32)   NULL,       -- lo informado por Mercado Pago
    mp_status_detail   VARCHAR(64)   NULL,
    mp_updated_at      DATETIME(6)   NULL,
    processing_since   DATETIME(6)   NULL,       -- desde cuando esta "processing"
    staff_alerted_at   DATETIME(6)   NULL,       -- alerta de las 48 horas
    expiration_time    VARCHAR(32)   NOT NULL,
    expires_at         DATETIME(6)   NOT NULL,
    mp_expires_at      DATETIME(6)   NOT NULL,
    created_at         DATETIME(6)   NOT NULL,
    updated_at         DATETIME(6)   NOT NULL,
    -- Una sola order activa por pago.
    active_payment_id  BIGINT GENERATED ALWAYS AS (IF(status IN ('CREATING', 'READY', 'UNCONFIRMED'), payment_id, NULL)) VIRTUAL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_mp_orders_external_id (external_id),
    UNIQUE KEY uk_mp_orders_mp_order (mp_order_id),
    UNIQUE KEY uk_mp_orders_active (active_payment_id),
    KEY ix_mp_orders_reference (external_reference),
    CONSTRAINT fk_mp_orders_payment FOREIGN KEY (payment_id) REFERENCES payments (id),
    CONSTRAINT chk_mp_orders_status CHECK (status IN ('CREATING', 'READY', 'UNCONFIRMED', 'FAILED', 'SUPERSEDED')),
    CONSTRAINT chk_mp_orders_money CHECK (amount > 0 AND currency = 'ARS')
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Cada intento de pago que informe la order.
CREATE TABLE mp_transactions (
    id              BIGINT        NOT NULL AUTO_INCREMENT,
    payment_id      BIGINT        NOT NULL,
    order_row_id    BIGINT        NOT NULL,
    mp_payment_id   VARCHAR(64)   NOT NULL,
    status          VARCHAR(32)   NOT NULL,
    status_detail   VARCHAR(64)   NULL,
    amount          DECIMAL(19,2) NOT NULL,
    paid_amount     DECIMAL(19,2) NULL,
    requires_review BIT(1)        NOT NULL DEFAULT b'0',
    created_at      DATETIME(6)   NOT NULL,
    updated_at      DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_mp_transactions_mp_payment (mp_payment_id),
    KEY ix_mp_transactions_payment (payment_id),
    CONSTRAINT fk_mp_transactions_payment FOREIGN KEY (payment_id) REFERENCES payments (id),
    CONSTRAINT fk_mp_transactions_order FOREIGN KEY (order_row_id) REFERENCES mp_orders (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Reembolsos y contracargos: se registran y alertan; el stock no cambia solo.
CREATE TABLE mp_adjustments (
    id               BIGINT        NOT NULL AUTO_INCREMENT,
    payment_id       BIGINT        NOT NULL,
    kind             VARCHAR(16)   NOT NULL,
    mp_adjustment_id VARCHAR(64)   NOT NULL,
    mp_payment_id    VARCHAR(64)   NULL,
    amount           DECIMAL(19,2) NULL,
    status           VARCHAR(32)   NOT NULL,
    reviewed_at      DATETIME(6)   NULL,
    reviewer_user_id BIGINT        NULL,
    created_at       DATETIME(6)   NOT NULL,
    updated_at       DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_mp_adjustments_mp (kind, mp_adjustment_id),
    KEY ix_mp_adjustments_payment (payment_id),
    CONSTRAINT fk_mp_adjustments_payment FOREIGN KEY (payment_id) REFERENCES payments (id),
    CONSTRAINT chk_mp_adjustments_kind CHECK (kind IN ('REFUND', 'CHARGEBACK'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Auditoria de avisos recibidos. Sin datos personales ni secretos.
CREATE TABLE mp_webhook_events (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    request_id      VARCHAR(100) NULL,
    data_id         VARCHAR(64)  NOT NULL,
    topic           VARCHAR(40)  NOT NULL,
    action          VARCHAR(60)  NULL,
    signature_valid BIT(1)       NOT NULL,
    received_at     DATETIME(6)  NOT NULL,
    processed_at    DATETIME(6)  NULL,
    result          VARCHAR(32)  NULL,
    PRIMARY KEY (id),
    KEY ix_mp_webhook_events_data (data_id, received_at),
    KEY ix_mp_webhook_events_request (request_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Alerta al personal (la usara la etapa de webhooks).
ALTER TABLE notifications MODIFY COLUMN type enum('NEW_PROMOTION','ORDER_CANCELLED','ORDER_COMPLETED','ORDER_CONFIRMED','ORDER_CREATED','ORDER_PREPARING','PASSWORD_CHANGED','USER_REGISTRATION','ORDER_EXPIRED','TRANSFER_DECLARED','PAYMENT_APPROVED','PAYMENT_REJECTED','PURCHASE_CONFIRMED','PAYMENT_ALERT') NOT NULL;
