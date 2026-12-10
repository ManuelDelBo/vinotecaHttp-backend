-- ============================================================================
-- Etapa 15 - Archivo : V15_90__rollback.sql
-- Tipo    : REVERSA DESTRUCTIVA. Borra los datos de cobro y las copias por pedido: antes hacer un backup y volver el
--           backend a la version anterior. Si ya hay datos cargados, no borra nada salvo que se ejecute antes:
--           SET @confirmar_borrado = 'SI';
-- ============================================================================

SET NAMES utf8mb4;

DROP PROCEDURE IF EXISTS v15_rollback;
DELIMITER $$
CREATE PROCEDURE v15_rollback()
BEGIN
    IF COALESCE(@confirmar_borrado, '') <> 'SI'
       AND (EXISTS (SELECT 1 FROM transfer_settings) OR EXISTS (SELECT 1 FROM payments WHERE transfer_cbu IS NOT NULL)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Hay datos de cobro guardados: no se borra nada';
    END IF;

    DROP TABLE transfer_settings;
    ALTER TABLE payments
        DROP COLUMN transfer_holder,
        DROP COLUMN transfer_bank,
        DROP COLUMN transfer_cbu,
        DROP COLUMN transfer_alias;
END$$
DELIMITER ;

CALL v15_rollback();
DROP PROCEDURE v15_rollback;
