-- ============================================================================
-- Etapa 4 - Fecha de nacimiento y mayoria de edad
-- Archivo : V4_99__postvalidacion.sql
-- Tipo    : SOLO LECTURA
--
-- Confirma que V4_01 dejo la columna como se espera y que todos los usuarios tienen una
-- fecha de nacimiento de persona mayor de edad. Cualquier fila con estado 'FALTANTE' o
-- 'ERROR' indica un problema.
-- ============================================================================

SELECT 'columna users.birth_date (DATE, NOT NULL)' AS control,
       IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users'
   AND COLUMN_NAME = 'birth_date' AND DATA_TYPE = 'date' AND IS_NULLABLE = 'NO';

SELECT 'usuarios sin fecha de nacimiento' AS control,
       IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM users
 WHERE birth_date IS NULL;

SELECT 'usuarios menores de 18 anios' AS control,
       IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM users
 WHERE birth_date > DATE_SUB(CURDATE(), INTERVAL 18 YEAR);

-- Informativo (no es un control): como quedaron las fechas. Justo despues de V4_01 todos los usuarios
-- existentes comparten una unica fecha ficticia.
SELECT COUNT(*) AS usuarios,
       COUNT(DISTINCT birth_date) AS fechas_distintas,
       MIN(birth_date) AS fecha_minima,
       MAX(birth_date) AS fecha_maxima
  FROM users;
