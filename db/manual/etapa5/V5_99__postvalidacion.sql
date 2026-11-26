-- ============================================================================
-- Etapa 5 - Transferencia del carrito de invitado (idempotencia)
-- Archivo : V5_99__postvalidacion.sql
-- Tipo    : SOLO LECTURA
--
-- Confirma que V5_01 dejo la tabla como se espera. Cualquier fila con estado
-- 'FALTANTE' o 'ERROR' indica un problema.
-- ============================================================================

SELECT 'tabla cart_transfers' AS control,
       IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cart_transfers';

SELECT 'columnas de cart_transfers (8)' AS control,
       IF(COUNT(*) = 8, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cart_transfers'
   AND IS_NULLABLE = 'NO'
   AND COLUMN_NAME IN ('id', 'user_id', 'transfer_id', 'strategy', 'request_hash',
                       'transferred_lines', 'skipped_lines', 'created_at');

SELECT 'clave unica (user_id, transfer_id)' AS control,
       IF(COUNT(*) = 2 AND MAX(NON_UNIQUE) = 0, 'OK', 'FALTANTE') AS estado
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cart_transfers'
   AND INDEX_NAME = 'uk_cart_transfers_user_transfer';

SELECT 'clave foranea cart_transfers -> users (CASCADE)' AS control,
       IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.REFERENTIAL_CONSTRAINTS
 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'cart_transfers'
   AND CONSTRAINT_NAME = 'fk_cart_transfers_user' AND DELETE_RULE = 'CASCADE';

-- Informativo (no es un control): inmediatamente despues de V5_01 la tabla esta vacia.
SELECT COUNT(*) AS transferencias_registradas FROM cart_transfers;
