-- Etapa 20 - Mercado Pago Checkout Pro (Orders API)
-- Tipo: REVERSA. Antes detener el backend y volver a la version anterior. Con registros no borra nada salvo
-- SET @confirmar_borrado = 'SI';  No toca pedidos ni pagos.

SET NAMES utf8mb4;

DROP PROCEDURE IF EXISTS v20_rollback;
DELIMITER $$
CREATE PROCEDURE v20_rollback()
BEGIN
    DECLARE filas BIGINT DEFAULT 0;
    DECLARE n BIGINT DEFAULT 0;

    IF EXISTS (SELECT 1 FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'mp_orders') THEN
        SELECT COUNT(*) INTO n FROM mp_orders; SET filas = filas + n;
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'mp_transactions') THEN
        SELECT COUNT(*) INTO n FROM mp_transactions; SET filas = filas + n;
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'mp_adjustments') THEN
        SELECT COUNT(*) INTO n FROM mp_adjustments; SET filas = filas + n;
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'mp_webhook_events') THEN
        SELECT COUNT(*) INTO n FROM mp_webhook_events; SET filas = filas + n;
    END IF;
    SELECT COUNT(*) INTO n FROM notifications WHERE type = 'PAYMENT_ALERT'; SET filas = filas + n;

    IF filas > 0 AND COALESCE(@confirmar_borrado, '') <> 'SI' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Hay registros de Mercado Pago: no se borra nada';
    END IF;

    DELETE FROM notifications WHERE type = 'PAYMENT_ALERT';
    DROP TABLE IF EXISTS mp_webhook_events, mp_adjustments, mp_transactions, mp_orders;
    ALTER TABLE notifications MODIFY COLUMN type enum('NEW_PROMOTION','ORDER_CANCELLED','ORDER_COMPLETED','ORDER_CONFIRMED','ORDER_CREATED','ORDER_PREPARING','PASSWORD_CHANGED','USER_REGISTRATION','ORDER_EXPIRED','TRANSFER_DECLARED','PAYMENT_APPROVED','PAYMENT_REJECTED','PURCHASE_CONFIRMED') NOT NULL;
END$$
DELIMITER ;
CALL v20_rollback();
DROP PROCEDURE v20_rollback;
