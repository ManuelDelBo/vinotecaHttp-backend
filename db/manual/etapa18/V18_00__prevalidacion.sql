-- Etapa 18 - Prevalidacion (solo lectura). Si algo dice BLOQUEO, no seguir.
SELECT 'V17 aplicada' AS control, IF(COUNT(*) = 1, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_reviews';

SELECT 'restricciones de V17 presentes' AS control, IF(COUNT(*) = 2, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.TABLE_CONSTRAINTS
 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_reviews'
   AND CONSTRAINT_NAME IN ('chk_payment_reviews_decision', 'chk_payment_reviews_reason');

SELECT 'V18 sin aplicar' AS control, IF(COUNT(*) = 0, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_reviews' AND INDEX_NAME = 'uk_payment_reviews_cancellation';

SELECT COUNT(*) AS revisiones FROM payment_reviews;
