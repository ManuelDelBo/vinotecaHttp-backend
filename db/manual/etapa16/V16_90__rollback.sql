-- ============================================================================
-- Etapa 16 - Aviso y baja de transferencias
-- Archivo : V16_90__rollback.sql
-- Tipo    : REVERSA DESTRUCTIVA. Antes: backup y backend anterior. Si hay avisos o bajas guardados, no borra nada
--           salvo que se ejecute antes: SET @confirmar_borrado = 'SI';
-- ============================================================================

DROP PROCEDURE IF EXISTS v16_rollback;
DELIMITER $$
CREATE PROCEDURE v16_rollback()
BEGIN
    IF COALESCE(@confirmar_borrado, '') <> 'SI'
       AND EXISTS (SELECT 1 FROM payments WHERE transfer_declared_at IS NOT NULL OR transfer_cancelled_at IS NOT NULL) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Hay avisos o bajas de transferencia: no se borra nada';
    END IF;

    ALTER TABLE payments
        DROP COLUMN transfer_declared_at,
        DROP COLUMN transfer_cancelled_at;
END$$
DELIMITER ;

CALL v16_rollback();
DROP PROCEDURE v16_rollback;
