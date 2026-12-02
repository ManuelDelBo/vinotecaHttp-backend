-- ============================================================================
-- Etapa 7 - Campanas y promociones
-- Archivo : V7_00__prevalidacion.sql
-- Version : 2.0
-- Tipo    : SOLO LECTURA (SELECT, variables de sesion y PREPARE de SELECT; no modifica datos ni estructura, ni crea tablas temporales).
--
-- Se ejecuta ANTES de V7_01 (cualquier fila 'BLOQUEO' impide aplicarla) y se vuelve a ejecutar DESPUES (y sobre la copia
-- restaurada del backup): las salidas se comparan. Las secciones 2 a 7 excluyen lo que agrega la V7 (las 4 tablas nuevas,
-- la clave foranea de order_items y los 14 valores nuevos del ENUM de permisos), asi que sobre los mismos datos su
-- salida es IDENTICA antes y despues de V7_01 (se normaliza solo lo que V7_01 cambia a proposito: el indice de la nueva
-- clave foranea en order_items.promotion_id y el valor por defecto de role_permits.permits_id) y en una restauracion del backup previo.
--
-- COMO SE CALCULAN LAS HUELLAS (mismo metodo que V6_00)
--   Columnas   TODAS las columnas de cada tabla (information_schema.COLUMNS), en orden de posicion.
--   Filas      ORDER BY la clave primaria (role_permits: permit_id y role_id): orden determinista; MD5 de todas las filas
--              unidas con ';' y, en orders y order_items, ademas un MD5 por fila.
--   Valores    N: (NULL) o V:<texto>; HEX para binarios y BIT; CAST AS CHAR para el resto (el ENUM sale como texto),
--              unidos con CHAR(31). Los decimales conservan su escala; las fechas llevan microsegundos.
--   Estructura columnas, indices, restricciones, claves foraneas, CHECK y tablas, excluyendo lo de la V7. El texto de un
--              CHECK se compara sin el introductor de juego de caracteres.
-- ============================================================================

SET NAMES utf8mb4;
SET SESSION time_zone = '+00:00';
SET SESSION group_concat_max_len = 100000000;

-- ---------------------------------------------------------------- 1. base y estado

SELECT '1. base y estado' AS seccion;

SELECT DATABASE() AS esquema_actual, @@version AS version_mysql, @@port AS puerto_interno_del_servidor;

SELECT IF(COUNT(*) = 0, 'V7 NO aplicada (tablas nuevas ausentes)',
          IF(COUNT(*) = 4, 'V7 YA aplicada (4 tablas nuevas presentes)', CONCAT('ESTADO PARCIAL: ', COUNT(*), ' de 4 tablas'))) AS estado_v7
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('campaigns', 'promotions', 'promotion_variants', 'promotion_scopes');

SELECT 'V6 aplicada (8 columnas de desglose en pedidos)' AS control,
       IF(COUNT(*) = 8, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND ((TABLE_NAME = 'order_items' AND COLUMN_NAME IN ('original_unit_price', 'discount_amount', 'price_source',
                                                        'promotion_id', 'promotion_name_snapshot', 'promotion_detail_snapshot'))
     OR (TABLE_NAME = 'orders' AND COLUMN_NAME IN ('items_original_total', 'promotions_discount_total')));

SELECT CONCAT('la tabla ', t.n, ' todavia no existe') AS control, IF(COUNT(i.TABLE_NAME) = 0, 'OK', 'BLOQUEO') AS estado
  FROM (SELECT 'campaigns' AS n UNION ALL SELECT 'promotions' UNION ALL SELECT 'promotion_variants'
        UNION ALL SELECT 'promotion_scopes') t
  LEFT JOIN information_schema.TABLES i ON i.TABLE_SCHEMA = DATABASE() AND i.TABLE_NAME = t.n
 GROUP BY t.n ORDER BY t.n;

SELECT 'order_items.promotion_id es BIGINT con signo' AS control,
       IF(COLUMN_TYPE = 'bigint', 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_items' AND COLUMN_NAME = 'promotion_id';

SELECT 'items con promotion_id no nulo' AS control, IF(COUNT(*) = 0, 'OK', 'BLOQUEO') AS estado
  FROM order_items WHERE promotion_id IS NOT NULL;

SELECT 'id BIGINT con signo en products, categories, brands y product_variants (destinos de las claves)' AS control,
       IF(COUNT(*) = 4, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND COLUMN_NAME = 'id' AND COLUMN_TYPE = 'bigint'
   AND TABLE_NAME IN ('products', 'categories', 'brands', 'product_variants');

SELECT 'offers vacia' AS control, IF(COUNT(*) = 0, 'OK', 'AVISO: tiene datos') AS estado FROM offers;
SELECT 'offer_products vacia' AS control, IF(COUNT(*) = 0, 'OK', 'AVISO: tiene datos') AS estado FROM offer_products;

SELECT 'permit_entity.permit es un ENUM nativo' AS control, IF(DATA_TYPE = 'enum', 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit';

SELECT 'permisos nuevos todavia ausentes del ENUM' AS control,
       IF(SUM(COLUMN_TYPE LIKE '%''CAMPAIGN_CREATE''%') = 0, 'OK', 'AVISO: ya estan') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit';

SELECT 'permisos CAMPAIGN_*/PROMOTION_* ya cargados como filas' AS control,
       IF(COUNT(*) = 0, 'OK', 'AVISO: ya hay filas') AS estado
  FROM permit_entity WHERE permit LIKE 'CAMPAIGN\\_%' OR permit LIKE 'PROMOTION\\_%';

-- Columna heredada de role_permits (en desarrollo existe y la linea base no la trae): la aplicacion inserta
-- (role_id, permit_id) y, si permits_id es NOT NULL sin valor por defecto, el alta de permisos nuevos falla (error 1364).
SELECT 'role_permits.permits_id (columna heredada)' AS elemento, IS_NULLABLE AS admite_nulos,
       IFNULL(COLUMN_DEFAULT, '<sin valor por defecto>') AS valor_por_defecto,
       IF(IS_NULLABLE = 'NO' AND COLUMN_DEFAULT IS NULL, 'BLOQUEA el alta de permisos: la V7 le fija DEFAULT 0', 'OK') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'role_permits' AND COLUMN_NAME = 'permits_id';

-- ENUM de permisos SIN los 14 valores de la V7 (para comparar antes y despues).
SET @permit_enum := (SELECT COLUMN_TYPE FROM information_schema.COLUMNS
                      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit');
SET @permit_enum_base := @permit_enum;
SET @permit_enum_base := REPLACE(@permit_enum_base, ',''CAMPAIGN_CREATE''', '');
SET @permit_enum_base := REPLACE(@permit_enum_base, ',''CAMPAIGN_READ''', '');
SET @permit_enum_base := REPLACE(@permit_enum_base, ',''CAMPAIGN_LIST''', '');
SET @permit_enum_base := REPLACE(@permit_enum_base, ',''CAMPAIGN_UPDATE''', '');
SET @permit_enum_base := REPLACE(@permit_enum_base, ',''CAMPAIGN_ACTIVATE''', '');
SET @permit_enum_base := REPLACE(@permit_enum_base, ',''CAMPAIGN_DEACTIVATE''', '');
SET @permit_enum_base := REPLACE(@permit_enum_base, ',''CAMPAIGN_SEND_EMAIL''', '');
SET @permit_enum_base := REPLACE(@permit_enum_base, ',''PROMOTION_CREATE''', '');
SET @permit_enum_base := REPLACE(@permit_enum_base, ',''PROMOTION_READ''', '');
SET @permit_enum_base := REPLACE(@permit_enum_base, ',''PROMOTION_LIST''', '');
SET @permit_enum_base := REPLACE(@permit_enum_base, ',''PROMOTION_UPDATE''', '');
SET @permit_enum_base := REPLACE(@permit_enum_base, ',''PROMOTION_ACTIVATE''', '');
SET @permit_enum_base := REPLACE(@permit_enum_base, ',''PROMOTION_DEACTIVATE''', '');
SET @permit_enum_base := REPLACE(@permit_enum_base, ',''PROMOTION_MANAGE_SCOPE''', '');

SELECT 'permit_entity.permit sin los valores de la V7' AS elemento,
       CHAR_LENGTH(@permit_enum_base) AS largo_definicion, MD5(@permit_enum_base) AS huella;

-- ---------------------------------------------------------------- 2. conteo exacto de las tablas (sin las de la V7)

SELECT '2. conteo exacto de todas las tablas' AS seccion;

SELECT GROUP_CONCAT(CONCAT('SELECT ''', TABLE_NAME, ''' AS tabla, COUNT(*) AS filas FROM `', TABLE_NAME, '`')
                    ORDER BY TABLE_NAME SEPARATOR ' UNION ALL ')
  INTO @conteos
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE'
   AND TABLE_NAME NOT IN ('campaigns', 'promotions', 'promotion_variants', 'promotion_scopes');

SET @conteos := CONCAT('SELECT * FROM (', @conteos, ') t ORDER BY tabla');
PREPARE sentencia FROM @conteos;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

-- ---------------------------------------------------------------- 3. columnas incluidas en las huellas

SELECT '3. columnas incluidas en las huellas (todas, en orden de posicion)' AS seccion;

SELECT TABLE_NAME AS tabla,
       COUNT(*) AS columnas,
       GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION SEPARATOR ',') AS lista,
       MD5(GROUP_CONCAT(CONCAT(COLUMN_NAME, ':', DATA_TYPE) ORDER BY ORDINAL_POSITION SEPARATOR ',')) AS huella_de_la_lista
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME IN ('orders', 'order_items', 'permit_entity', 'role_permits', 'role_entity', 'products',
                      'product_variants', 'categories', 'brands')
 GROUP BY TABLE_NAME
 ORDER BY TABLE_NAME;

-- Expresion por columna (N: / V:<valor>; HEX para binarios y BIT; CAST AS CHAR para el resto), por tabla.
-- Solo variables de sesion: no se crea ninguna tabla (ni temporal).
SELECT GROUP_CONCAT(CONCAT('CONCAT(IF(`', COLUMN_NAME, '` IS NULL, ''N'', ''V''), '':'', IFNULL(',
                  IF(DATA_TYPE IN ('binary', 'varbinary', 'tinyblob', 'blob', 'mediumblob', 'longblob', 'bit'),
                     CONCAT('HEX(`', COLUMN_NAME, '`)'),
                     CONCAT('CAST(`', COLUMN_NAME, '` AS CHAR)')),
                  ', ''''))') ORDER BY ORDINAL_POSITION SEPARATOR ', ')
  INTO @c_orders FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orders';

SELECT GROUP_CONCAT(CONCAT('CONCAT(IF(`', COLUMN_NAME, '` IS NULL, ''N'', ''V''), '':'', IFNULL(',
                  IF(DATA_TYPE IN ('binary', 'varbinary', 'tinyblob', 'blob', 'mediumblob', 'longblob', 'bit'),
                     CONCAT('HEX(`', COLUMN_NAME, '`)'),
                     CONCAT('CAST(`', COLUMN_NAME, '` AS CHAR)')),
                  ', ''''))') ORDER BY ORDINAL_POSITION SEPARATOR ', ')
  INTO @c_items FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_items';

-- ---------------------------------------------------------------- 4. huella global por tabla

SELECT '4. huella global por tabla (filas ordenadas por clave primaria)' AS seccion;

SELECT GROUP_CONCAT(
           CONCAT('SELECT ''', tabla, ''' AS tabla, COUNT(*) AS filas, ',
                  'MD5(GROUP_CONCAT(CONCAT_WS(CHAR(31 USING utf8mb4), ', expresiones, ') ORDER BY ',
                  IF(tabla = 'role_permits', 'permit_id, role_id', 'id'), ' SEPARATOR '';'')) AS huella FROM `', tabla, '`')
           ORDER BY tabla SEPARATOR ' UNION ALL ')
  INTO @huella
  FROM (SELECT TABLE_NAME AS tabla,
               GROUP_CONCAT(CONCAT('CONCAT(IF(`', COLUMN_NAME, '` IS NULL, ''N'', ''V''), '':'', IFNULL(',
                  IF(DATA_TYPE IN ('binary', 'varbinary', 'tinyblob', 'blob', 'mediumblob', 'longblob', 'bit'),
                     CONCAT('HEX(`', COLUMN_NAME, '`)'),
                     CONCAT('CAST(`', COLUMN_NAME, '` AS CHAR)')),
                  ', ''''))') ORDER BY ORDINAL_POSITION SEPARATOR ', ') AS expresiones
          FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME IN ('orders', 'order_items', 'permit_entity', 'role_permits', 'role_entity', 'products',
                              'product_variants', 'categories', 'brands')
         GROUP BY TABLE_NAME) por_tabla;

SET @huella := CONCAT('SELECT * FROM (', @huella, ') t ORDER BY tabla');
PREPARE sentencia FROM @huella;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

-- ---------------------------------------------------------------- 5. huella por fila (pedidos)

SELECT '5. huella por fila' AS seccion;

SET @por_fila := CONCAT(
    'SELECT ''orders'' AS tabla, id, MD5(CONCAT_WS(CHAR(31 USING utf8mb4), ', @c_orders, ')) AS huella_fila FROM orders ',
    'UNION ALL SELECT ''order_items'', id, MD5(CONCAT_WS(CHAR(31 USING utf8mb4), ', @c_items, ')) FROM order_items ',
    'ORDER BY 1, 2');
PREPARE sentencia FROM @por_fila;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

-- ---------------------------------------------------------------- 6. estructura (sin los objetos de la V7)

SELECT '6. estructura: columnas, indices, claves, CHECK y objetos programables (sin lo de la V7)' AS seccion;

SELECT 'estructura' AS elemento, COUNT(*) AS elementos, MD5(GROUP_CONCAT(x ORDER BY x SEPARATOR '\n')) AS huella
  FROM (
        SELECT CONCAT_WS(CHAR(31 USING utf8mb4), 'COLUMNA', TABLE_NAME, COLUMN_NAME, ORDINAL_POSITION,
                         IF(TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit', @permit_enum_base, COLUMN_TYPE),
                         IS_NULLABLE, IF(TABLE_NAME = 'role_permits' AND COLUMN_NAME = 'permits_id', '<normalizado>', IFNULL(COLUMN_DEFAULT, '<NULL>')),
                         EXTRA, IFNULL(CHARACTER_SET_NAME, ''), IFNULL(COLLATION_NAME, ''),
                         IF(TABLE_NAME = 'order_items' AND COLUMN_NAME = 'promotion_id', '<normalizado>', COLUMN_KEY)) AS x
          FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME NOT IN ('campaigns', 'promotions', 'promotion_variants', 'promotion_scopes')
        UNION ALL
        SELECT CONCAT_WS(CHAR(31 USING utf8mb4), 'INDICE', TABLE_NAME, INDEX_NAME, SEQ_IN_INDEX, COLUMN_NAME, NON_UNIQUE,
                         IFNULL(SUB_PART, ''), INDEX_TYPE)
          FROM information_schema.STATISTICS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME NOT IN ('campaigns', 'promotions', 'promotion_variants', 'promotion_scopes')
           AND NOT (TABLE_NAME = 'order_items' AND INDEX_NAME = 'fk_order_items_promotion')
        UNION ALL
        SELECT CONCAT_WS(CHAR(31 USING utf8mb4), 'RESTRICCION', TABLE_NAME, CONSTRAINT_NAME, CONSTRAINT_TYPE)
          FROM information_schema.TABLE_CONSTRAINTS
         WHERE CONSTRAINT_SCHEMA = DATABASE()
           AND TABLE_NAME NOT IN ('campaigns', 'promotions', 'promotion_variants', 'promotion_scopes')
           AND CONSTRAINT_NAME <> 'fk_order_items_promotion'
        UNION ALL
        SELECT CONCAT_WS(CHAR(31 USING utf8mb4), 'CLAVE_FORANEA', TABLE_NAME, CONSTRAINT_NAME, REFERENCED_TABLE_NAME,
                         UPDATE_RULE, DELETE_RULE)
          FROM information_schema.REFERENTIAL_CONSTRAINTS
         WHERE CONSTRAINT_SCHEMA = DATABASE()
           AND TABLE_NAME NOT IN ('campaigns', 'promotions', 'promotion_variants', 'promotion_scopes')
           AND CONSTRAINT_NAME <> 'fk_order_items_promotion'
        UNION ALL
        SELECT CONCAT_WS(CHAR(31 USING utf8mb4), 'CHECK', CONSTRAINT_NAME,
                         REPLACE(REPLACE(REPLACE(CHECK_CLAUSE, '_latin1', ''), '_utf8mb4', ''), '_utf8mb3', ''))
          FROM information_schema.CHECK_CONSTRAINTS
         WHERE CONSTRAINT_SCHEMA = DATABASE()
           AND CONSTRAINT_NAME NOT LIKE 'chk\_campaigns\_%' AND CONSTRAINT_NAME NOT LIKE 'chk\_promotions\_%'
           AND CONSTRAINT_NAME NOT LIKE 'chk\_promotion\_variants\_%' AND CONSTRAINT_NAME NOT LIKE 'chk\_promotion\_scopes\_%'
        UNION ALL
        SELECT CONCAT_WS(CHAR(31 USING utf8mb4), 'TABLA', TABLE_NAME, TABLE_TYPE, IFNULL(ENGINE, ''), IFNULL(TABLE_COLLATION, ''))
          FROM information_schema.TABLES
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME NOT IN ('campaigns', 'promotions', 'promotion_variants', 'promotion_scopes')
       ) elementos;

SELECT (SELECT COUNT(*) FROM information_schema.VIEWS WHERE TABLE_SCHEMA = DATABASE()) AS vistas,
       (SELECT COUNT(*) FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA = DATABASE()) AS rutinas,
       (SELECT COUNT(*) FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA = DATABASE()) AS triggers,
       (SELECT COUNT(*) FROM information_schema.EVENTS WHERE EVENT_SCHEMA = DATABASE()) AS eventos;

-- ---------------------------------------------------------------- 7. coherencia de los datos existentes

SELECT '7. coherencia de datos' AS seccion;

SELECT 'pedidos cuyo total no es la suma de sus items' AS control, IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM orders o
 WHERE o.total <> (SELECT COALESCE(SUM(i.subtotal), 0) FROM order_items i WHERE i.order_id = o.id);

SELECT 'items sin pedido (huerfanos)' AS control, IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM order_items i
 WHERE NOT EXISTS (SELECT 1 FROM orders o WHERE o.id = i.order_id);

SELECT 'permisos ya cargados que el ENUM no admite' AS control, IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM permit_entity p
 WHERE LOCATE(CONCAT('''', p.permit, ''''), @permit_enum) = 0;
