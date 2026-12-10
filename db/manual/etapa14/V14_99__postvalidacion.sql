-- ============================================================================
-- Etapa 14 - Archivo : V14_99__postvalidacion.sql
-- Tipo    : SOLO LECTURA. 'FALTANTE' = problema. La seccion 2 se completa despues de arrancar el backend nuevo.
-- ============================================================================

SELECT '1. PAYMENT_CONFIRM en el ENUM' AS control,
       IF(COLUMN_TYPE LIKE '%''PAYMENT_CONFIRM''%', 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit';

SELECT '2. asignaciones' AS control, r.role, p.permit
  FROM role_permits rp
  JOIN role_entity r ON r.id = rp.role_id
  JOIN permit_entity p ON p.id = rp.permit_id
 WHERE p.permit IN ('PAYMENT_CONFIRM', 'PAYMENT_READ')
 ORDER BY r.role, p.permit;
