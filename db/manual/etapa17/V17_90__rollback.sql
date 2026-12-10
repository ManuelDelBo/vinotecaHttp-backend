-- ============================================================================
-- Etapa 17 - Confirmacion manual de transferencias y avisos internos
-- Archivo : V17_90__rollback.sql
-- Tipo    : REVERSA DESTRUCTIVA. Antes: backup y backend anterior. Si hay revisiones o avisos de compra, no borra nada
--           salvo que se ejecute antes: SET @confirmar_borrado = 'SI';
-- ============================================================================

DROP PROCEDURE IF EXISTS v17_rollback;
DELIMITER $$
CREATE PROCEDURE v17_rollback()
BEGIN
    -- Sirve tambien si la migracion quedo a medias: cada paso mira primero si hay algo que deshacer.
    DECLARE has_reviews INT DEFAULT (SELECT COUNT(*) FROM information_schema.TABLES
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_reviews');
    DECLARE has_column INT DEFAULT (SELECT COUNT(*) FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications' AND COLUMN_NAME = 'order_id');
    DECLARE has_data INT DEFAULT 0;

    IF has_reviews = 1 THEN
        SET has_data = has_data + (SELECT COUNT(*) FROM payment_reviews);
    END IF;
    IF has_column = 1 THEN
        SET has_data = has_data + (SELECT COUNT(*) FROM notifications WHERE order_id IS NOT NULL);
    END IF;

    IF COALESCE(@confirmar_borrado, '') <> 'SI' AND has_data > 0 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Hay revisiones o avisos de compra: no se borra nada';
    END IF;

    DROP TABLE IF EXISTS payment_reviews;

    IF has_column = 1 THEN
        -- MySQL quita el indice automatico de user_id al crear la clave unica: se repone, con el nombre de la clave
        -- foranea original, antes de quitar la unica.
        IF NOT EXISTS (SELECT 1 FROM information_schema.STATISTICS
                        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications' AND COLUMN_NAME = 'user_id'
                          AND SEQ_IN_INDEX = 1 AND INDEX_NAME <> 'uk_notifications_user_type_order') THEN
            SET @sql = (SELECT CONCAT('ALTER TABLE notifications ADD KEY `', CONSTRAINT_NAME, '` (user_id)')
                          FROM information_schema.KEY_COLUMN_USAGE
                         WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications' AND COLUMN_NAME = 'user_id'
                           AND REFERENCED_TABLE_NAME = 'users' LIMIT 1);
            PREPARE restore_index FROM @sql;
            EXECUTE restore_index;
            DEALLOCATE PREPARE restore_index;
        END IF;

        ALTER TABLE notifications DROP FOREIGN KEY fk_notifications_order;
        ALTER TABLE notifications
            DROP INDEX uk_notifications_user_type_order,
            DROP COLUMN order_id;
    END IF;
END$$
DELIMITER ;

CALL v17_rollback();
DROP PROCEDURE v17_rollback;
