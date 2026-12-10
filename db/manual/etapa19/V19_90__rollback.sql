-- Etapa 19 - Rollback. Antes, volver al backend anterior. Los avisos que solo existen con V19 se borran, y solo con
-- SET @confirmar_borrado = 'SI';
DROP PROCEDURE IF EXISTS v19_rollback;

DELIMITER $$
CREATE PROCEDURE v19_rollback()
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications' AND COLUMN_NAME = 'event_seq') THEN
        IF COALESCE(@confirmar_borrado, '') <> 'SI' AND EXISTS (
                SELECT 1 FROM notifications WHERE type IN ('ORDER_EXPIRED','TRANSFER_DECLARED','PAYMENT_APPROVED','PAYMENT_REJECTED','PURCHASE_CONFIRMED') OR event_seq <> 0 OR CHAR_LENGTH(message) > 255) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Hay avisos de V19: no se borra nada';
        END IF;

        DELETE FROM notifications WHERE type IN ('ORDER_EXPIRED','TRANSFER_DECLARED','PAYMENT_APPROVED','PAYMENT_REJECTED','PURCHASE_CONFIRMED') OR event_seq <> 0 OR CHAR_LENGTH(message) > 255;

        ALTER TABLE notifications
            MODIFY COLUMN type ENUM('NEW_PROMOTION','ORDER_CANCELLED','ORDER_COMPLETED','ORDER_CONFIRMED','ORDER_CREATED','ORDER_PREPARING','PASSWORD_CHANGED','USER_REGISTRATION') NOT NULL,
            MODIFY COLUMN message VARCHAR(255) NOT NULL,
            ADD UNIQUE KEY uk_notifications_user_type_order (user_id, type, order_id),
            DROP INDEX uk_notifications_event,
            DROP COLUMN event_seq;
    END IF;
END$$
DELIMITER ;

CALL v19_rollback();
DROP PROCEDURE v19_rollback;
