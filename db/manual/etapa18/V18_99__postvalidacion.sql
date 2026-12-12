-- Etapa 18 - Postvalidacion (solo lectura).
SELECT 'restricciones nuevas' AS control, IF(COUNT(*) = 2, 'OK', 'FALTANTE') AS estado
  FROM information_schema.TABLE_CONSTRAINTS
 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_reviews'
   AND CONSTRAINT_NAME IN ('chk_payment_reviews_event', 'chk_payment_reviews_motive');

SELECT 'indice de cancelacion unica' AS control, IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_reviews' AND INDEX_NAME = 'uk_payment_reviews_cancellation';

SELECT COUNT(*) AS revisiones FROM payment_reviews;
