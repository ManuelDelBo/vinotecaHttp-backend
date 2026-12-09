-- Etapa 18 - Rollback. Se niega a borrar cancelaciones registradas sin SET @confirmar_borrado = 'SI';
DROP PROCEDURE IF EXISTS v18_rollback;

DELIMITER $$
CREATE PROCEDURE v18_rollback()
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'payment_reviews' AND INDEX_NAME = 'uk_payment_reviews_cancellation') THEN
        IF COALESCE(@confirmar_borrado, '') <> 'SI'
           AND EXISTS (SELECT 1 FROM payment_reviews WHERE decision = 'CANCELLED') THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Hay cancelaciones registradas: no se borra nada';
        END IF;

        DELETE FROM payment_reviews WHERE decision = 'CANCELLED';

        ALTER TABLE payment_reviews
            DROP INDEX uk_payment_reviews_cancellation,
            DROP CHECK chk_payment_reviews_event,
            DROP CHECK chk_payment_reviews_motive,
            ADD CONSTRAINT chk_payment_reviews_decision CHECK (decision IN ('CONFIRMED', 'REJECTED')),
            ADD CONSTRAINT chk_payment_reviews_reason
                CHECK (decision <> 'REJECTED' OR CHAR_LENGTH(TRIM(COALESCE(reason, ''))) > 0);
    END IF;
END$$
DELIMITER ;

CALL v18_rollback();
DROP PROCEDURE v18_rollback;
