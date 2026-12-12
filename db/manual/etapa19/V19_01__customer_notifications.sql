-- ============================================================================
-- Etapa 19 - Avisos internos para clientes
-- Archivo : V19_01__customer_notifications.sql
-- Tipo    : Tipos nuevos, mensaje mas largo, secuencia de evento y clave unica ampliada. Una sola sentencia.
--           Las filas existentes conservan sus valores (event_seq = 0).
-- ============================================================================

ALTER TABLE notifications
    MODIFY COLUMN type ENUM('NEW_PROMOTION','ORDER_CANCELLED','ORDER_COMPLETED','ORDER_CONFIRMED','ORDER_CREATED','ORDER_PREPARING','PASSWORD_CHANGED','USER_REGISTRATION','ORDER_EXPIRED','TRANSFER_DECLARED','PAYMENT_APPROVED','PAYMENT_REJECTED','PURCHASE_CONFIRMED') NOT NULL,
    MODIFY COLUMN message VARCHAR(600) NOT NULL,
    ADD COLUMN event_seq INT NOT NULL DEFAULT 0,
    ADD UNIQUE KEY uk_notifications_event (user_id, type, order_id, event_seq),
    DROP INDEX uk_notifications_user_type_order;
