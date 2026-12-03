-- ============================================================================
-- Etapa 6 - Historial de precios y descuentos en los pedidos
-- Archivo : V6_00__prevalidacion.sql
-- Version : 2.0
-- Tipo    : SOLO LECTURA (SELECT y variables de sesion; no modifica datos ni estructura).
--
-- Se ejecuta ANTES de V6_01 y se vuelve a ejecutar DESPUES (y sobre la copia restaurada del backup): las salidas se
-- comparan. Las secciones 3 a 7 excluyen las columnas y restricciones nuevas de la V6, asi que sobre los mismos datos
-- su salida es IDENTICA antes y despues de V6_01 y en una restauracion del backup previo.
--
-- COMO SE CALCULAN LAS HUELLAS (reproducible y sin ambiguedades)
--   Columnas   TODAS las columnas originales de la tabla (information_schema.COLUMNS), en orden de posicion
--              (ORDINAL_POSITION), sin las 8 columnas de la V6. La lista exacta y su MD5 se imprimen en la seccion 3.
--   Filas      ORDER BY id (clave primaria): orden determinista; la huella global es el MD5 de todas las filas unidas
--              con ';' y ademas hay un MD5 por fila (seccion 5) para ubicar cualquier diferencia.
--   Valores    Cada valor se codifica como  N:  (NULL)  o  V:<texto>  (con valor), asi un NULL nunca se confunde con
--              el texto 'NULL' ni con una cadena vacia. Los valores se unen con el separador CHAR(31) (separador de
--              unidad, que no aparece en datos de texto), no con '|' ni ','.
--   Texto      CAST(col AS CHAR) con la conexion en utf8mb4 (SET NAMES): el MD5 se calcula sobre los bytes UTF-8, sin
--              depender de la collation. Las columnas BINARY/VARBINARY/BLOB/BIT (por ejemplo los UUID external_id) se
--              codifican con HEX(): ningun byte se pierde ni se reinterpreta como texto.
--   Decimales  CAST(DECIMAL AS CHAR) conserva la escala declarada (20000.00 y 20000 son valores distintos): se detecta
--              hasta un cambio de escala.
--   Fechas     DATETIME(6) se imprime completo ('2026-11-26 14:21:36.642347') con microsegundos. Son DATETIME (no
--              TIMESTAMP): no dependen de la zona horaria de la sesion. Aun asi se fija time_zone = '+00:00'.
--   Cantidades CAST(INT AS CHAR), sin formato regional.
--   CHECK      El texto de un CHECK preexistente se compara sin el introductor de juego de caracteres (_latin1/_utf8mb4):
--              al reconstruir una tabla (V6_01 reconstruye orders y order_items) MySQL lo reescribe sin cambiar su significado.
--   Limite     group_concat_max_len se amplia para que ninguna lista se trunque.
-- ============================================================================

SET NAMES utf8mb4;
SET SESSION time_zone = '+00:00';
-- Las listas y huellas se arman con GROUP_CONCAT: sin ampliar el limite de la sesion se truncarian.
SET SESSION group_concat_max_len = 100000000;

-- ---------------------------------------------------------------- 1. base y estado

SELECT '1. base y estado' AS seccion;

SELECT DATABASE() AS esquema_actual, @@version AS version_mysql, @@port AS puerto_interno_del_servidor;

SELECT IF(COUNT(*) = 0, 'V6 NO aplicada (columnas nuevas ausentes)',
          IF(COUNT(*) = 8, 'V6 YA aplicada (8 columnas nuevas presentes)', CONCAT('ESTADO PARCIAL: ', COUNT(*), ' de 8 columnas'))) AS estado_v6
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND ((TABLE_NAME = 'order_items' AND COLUMN_NAME IN ('original_unit_price', 'discount_amount', 'price_source',
                                                        'promotion_id', 'promotion_name_snapshot', 'promotion_detail_snapshot'))
     OR (TABLE_NAME = 'orders' AND COLUMN_NAME IN ('items_original_total', 'promotions_discount_total')));

-- ---------------------------------------------------------------- 2. conteo exacto de todas las tablas

SELECT '2. conteo exacto de todas las tablas' AS seccion;

SELECT GROUP_CONCAT(CONCAT('SELECT ''', TABLE_NAME, ''' AS tabla, COUNT(*) AS filas FROM `', TABLE_NAME, '`')
                    ORDER BY TABLE_NAME SEPARATOR ' UNION ALL ')
  INTO @conteos
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE';

SET @conteos := CONCAT('SELECT * FROM (', @conteos, ') t ORDER BY tabla');
PREPARE sentencia FROM @conteos;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

-- ---------------------------------------------------------------- 3. columnas incluidas en las huellas

SELECT '3. columnas incluidas en las huellas (todas las originales, en orden de posicion)' AS seccion;

SELECT TABLE_NAME AS tabla,
       COUNT(*) AS columnas,
       GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION SEPARATOR ',') AS lista,
       MD5(GROUP_CONCAT(CONCAT(COLUMN_NAME, ':', DATA_TYPE) ORDER BY ORDINAL_POSITION SEPARATOR ',')) AS huella_de_la_lista
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('orders', 'order_items')
   AND COLUMN_NAME NOT IN ('items_original_total', 'promotions_discount_total',
                           'original_unit_price', 'discount_amount', 'price_source', 'promotion_id',
                           'promotion_name_snapshot', 'promotion_detail_snapshot')
 GROUP BY TABLE_NAME
 ORDER BY TABLE_NAME;

-- Expresion por columna: N: / V:<valor>; HEX para binarios y BIT; CAST AS CHAR para el resto.
SELECT GROUP_CONCAT(
           CONCAT('CONCAT(IF(`', COLUMN_NAME, '` IS NULL, ''N'', ''V''), '':'', IFNULL(',
                  IF(DATA_TYPE IN ('binary', 'varbinary', 'tinyblob', 'blob', 'mediumblob', 'longblob', 'bit'),
                     CONCAT('HEX(`', COLUMN_NAME, '`)'),
                     CONCAT('CAST(`', COLUMN_NAME, '` AS CHAR)')),
                  ', ''''))')
           ORDER BY ORDINAL_POSITION SEPARATOR ', ')
  INTO @columnas_orders
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orders'
   AND COLUMN_NAME NOT IN ('items_original_total', 'promotions_discount_total');

SELECT GROUP_CONCAT(
           CONCAT('CONCAT(IF(`', COLUMN_NAME, '` IS NULL, ''N'', ''V''), '':'', IFNULL(',
                  IF(DATA_TYPE IN ('binary', 'varbinary', 'tinyblob', 'blob', 'mediumblob', 'longblob', 'bit'),
                     CONCAT('HEX(`', COLUMN_NAME, '`)'),
                     CONCAT('CAST(`', COLUMN_NAME, '` AS CHAR)')),
                  ', ''''))')
           ORDER BY ORDINAL_POSITION SEPARATOR ', ')
  INTO @columnas_items
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_items'
   AND COLUMN_NAME NOT IN ('original_unit_price', 'discount_amount', 'price_source', 'promotion_id',
                           'promotion_name_snapshot', 'promotion_detail_snapshot');

-- ---------------------------------------------------------------- 4. huella global por tabla

SELECT '4. huella global por tabla (filas ordenadas por id)' AS seccion;

SET @huella := CONCAT(
    'SELECT ''orders'' AS tabla, COUNT(*) AS filas, MD5(GROUP_CONCAT(CONCAT_WS(CHAR(31 USING utf8mb4), ', @columnas_orders,
    ') ORDER BY id SEPARATOR '';'')) AS huella FROM orders UNION ALL ',
    'SELECT ''order_items'', COUNT(*), MD5(GROUP_CONCAT(CONCAT_WS(CHAR(31 USING utf8mb4), ', @columnas_items,
    ') ORDER BY id SEPARATOR '';'')) FROM order_items');
PREPARE sentencia FROM @huella;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

-- ---------------------------------------------------------------- 5. huella por fila

SELECT '5. huella por fila' AS seccion;

SET @por_fila := CONCAT(
    'SELECT ''orders'' AS tabla, id, MD5(CONCAT_WS(CHAR(31 USING utf8mb4), ', @columnas_orders, ')) AS huella_fila FROM orders ',
    'UNION ALL SELECT ''order_items'', id, MD5(CONCAT_WS(CHAR(31 USING utf8mb4), ', @columnas_items, ')) FROM order_items ',
    'ORDER BY 1, 2');
PREPARE sentencia FROM @por_fila;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

-- ---------------------------------------------------------------- 6. estructura (sin los objetos de la V6)

SELECT '6. estructura: columnas, indices, claves, CHECK y objetos programables (sin lo de la V6)' AS seccion;

SELECT 'estructura' AS elemento, COUNT(*) AS elementos, MD5(GROUP_CONCAT(x ORDER BY x SEPARATOR '\n')) AS huella
  FROM (
        SELECT CONCAT_WS(CHAR(31 USING utf8mb4), 'COLUMNA', TABLE_NAME, COLUMN_NAME, ORDINAL_POSITION, COLUMN_TYPE,
                         IS_NULLABLE, IFNULL(COLUMN_DEFAULT, '<NULL>'), EXTRA, IFNULL(CHARACTER_SET_NAME, ''),
                         IFNULL(COLLATION_NAME, ''), COLUMN_KEY) AS x
          FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE()
           AND NOT (TABLE_NAME = 'order_items' AND COLUMN_NAME IN ('original_unit_price', 'discount_amount', 'price_source',
                                                                  'promotion_id', 'promotion_name_snapshot', 'promotion_detail_snapshot'))
           AND NOT (TABLE_NAME = 'orders' AND COLUMN_NAME IN ('items_original_total', 'promotions_discount_total'))
        UNION ALL
        SELECT CONCAT_WS(CHAR(31 USING utf8mb4), 'INDICE', TABLE_NAME, INDEX_NAME, SEQ_IN_INDEX, COLUMN_NAME, NON_UNIQUE,
                         IFNULL(SUB_PART, ''), INDEX_TYPE)
          FROM information_schema.STATISTICS
         WHERE TABLE_SCHEMA = DATABASE()
        UNION ALL
        SELECT CONCAT_WS(CHAR(31 USING utf8mb4), 'RESTRICCION', TABLE_NAME, CONSTRAINT_NAME, CONSTRAINT_TYPE)
          FROM information_schema.TABLE_CONSTRAINTS
         WHERE CONSTRAINT_SCHEMA = DATABASE()
           AND CONSTRAINT_NAME NOT IN ('chk_order_items_price_breakdown', 'chk_orders_discount_breakdown')
        UNION ALL
        SELECT CONCAT_WS(CHAR(31 USING utf8mb4), 'CLAVE_FORANEA', TABLE_NAME, CONSTRAINT_NAME, REFERENCED_TABLE_NAME,
                         UPDATE_RULE, DELETE_RULE)
          FROM information_schema.REFERENTIAL_CONSTRAINTS
         WHERE CONSTRAINT_SCHEMA = DATABASE()
        UNION ALL
        -- MySQL reescribe el texto de un CHECK existente al reconstruir su tabla (introductor de juego de caracteres
        -- _latin1 / _utf8mb4 / _utf8mb3): mismo significado, distinto texto. Se normaliza para que no cuente como diferencia.
        SELECT CONCAT_WS(CHAR(31 USING utf8mb4), 'CHECK', CONSTRAINT_NAME,
                         REPLACE(REPLACE(REPLACE(CHECK_CLAUSE, '_latin1', ''), '_utf8mb4', ''), '_utf8mb3', ''))
          FROM information_schema.CHECK_CONSTRAINTS
         WHERE CONSTRAINT_SCHEMA = DATABASE()
           AND CONSTRAINT_NAME NOT IN ('chk_order_items_price_breakdown', 'chk_orders_discount_breakdown')
        UNION ALL
        SELECT CONCAT_WS(CHAR(31 USING utf8mb4), 'TABLA', TABLE_NAME, TABLE_TYPE, IFNULL(ENGINE, ''), IFNULL(TABLE_COLLATION, ''))
          FROM information_schema.TABLES
         WHERE TABLE_SCHEMA = DATABASE()
       ) elementos;

SELECT (SELECT COUNT(*) FROM information_schema.VIEWS WHERE TABLE_SCHEMA = DATABASE()) AS vistas,
       (SELECT COUNT(*) FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA = DATABASE()) AS rutinas,
       (SELECT COUNT(*) FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA = DATABASE()) AS triggers,
       (SELECT COUNT(*) FROM information_schema.EVENTS WHERE EVENT_SCHEMA = DATABASE()) AS eventos;

-- ---------------------------------------------------------------- 7. coherencia de los datos existentes

SELECT '7. coherencia de importes' AS seccion;

SELECT 'pedidos cuyo total no es la suma de sus items' AS control,
       IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM orders o
 WHERE o.total <> (SELECT COALESCE(SUM(i.subtotal), 0) FROM order_items i WHERE i.order_id = o.id);

SELECT 'items con subtotal distinto de unit_price x cantidad' AS control,
       IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM order_items
 WHERE subtotal <> unit_price * quantity;

SELECT 'items sin pedido (huerfanos)' AS control,
       IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM order_items i
 WHERE NOT EXISTS (SELECT 1 FROM orders o WHERE o.id = i.order_id);
