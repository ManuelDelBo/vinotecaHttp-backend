-- ============================================================================
-- Etapa 8 - Correo simple al publicar una campana
-- Archivo : V8_00__prevalidacion.sql
-- Version : 1.0
-- Tipo    : SOLO LECTURA (SELECT, variables de sesion y PREPARE de SELECT; no modifica datos ni estructura, ni crea tablas).
--
-- Se ejecuta ANTES de V8_01 (cualquier fila 'BLOQUEO' impide aplicarla) y se vuelve a ejecutar DESPUES (y sobre la copia
-- restaurada del backup): las secciones 2 a 6 excluyen lo que cambia la V8 (en campaigns: las columnas last_email_sent_at,
-- last_email_recipients y send_email_on_publish, y la restriccion chk_campaigns_email), asi que sobre los mismos datos su
-- salida es IDENTICA antes y despues de V8_01 y tras V8_90.
--
-- Huellas (mismo metodo que V6_00 y V7_00): todas las columnas de cada tabla en orden de posicion, filas ordenadas por clave
-- primaria, valores N:/V:<texto> (HEX para binarios y BIT) unidos con CHAR(31).
-- ============================================================================

SET NAMES utf8mb4;
SET SESSION time_zone = '+00:00';
SET SESSION group_concat_max_len = 100000000;

-- ---------------------------------------------------------------- 1. base y estado

SELECT '1. base y estado' AS seccion;

SELECT DATABASE() AS esquema_actual, @@version AS version_mysql, @@port AS puerto_interno_del_servidor;

SELECT IF(SUM(COLUMN_NAME = 'send_email_on_publish') = 1 AND SUM(COLUMN_NAME LIKE 'last\\_email\\_%') = 0,
          'V8 YA aplicada', IF(SUM(COLUMN_NAME = 'send_email_on_publish') = 0 AND SUM(COLUMN_NAME LIKE 'last\\_email\\_%') = 2,
          'V8 NO aplicada', 'ESTADO PARCIAL')) AS estado_v8
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'campaigns';

SELECT 'V7 aplicada (4 tablas de campanas y promociones)' AS control, IF(COUNT(*) = 4, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('campaigns', 'promotions', 'promotion_variants', 'promotion_scopes');

SELECT 'campaigns todavia tiene las columnas del correo manual (2)' AS control,
       IF(COUNT(*) = 2, 'OK', 'AVISO: ya no estan (V8 aplicada?)') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'campaigns'
   AND COLUMN_NAME IN ('last_email_sent_at', 'last_email_recipients');

SELECT 'campaigns todavia no tiene send_email_on_publish' AS control,
       IF(COUNT(*) = 0, 'OK', 'AVISO: ya existe') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'campaigns' AND COLUMN_NAME = 'send_email_on_publish';

-- Datos que la V8 eliminaria: si hay un envio registrado, hay que revisarlo antes (V8_01 tambien se detiene).
SET @datos_correo := (SELECT COUNT(*) FROM information_schema.COLUMNS
                       WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'campaigns' AND COLUMN_NAME = 'last_email_sent_at');
SET @consulta_correo := IF(@datos_correo = 1,
    'SELECT ''campanas con un envio de correo registrado (V8 elimina esas columnas)'' AS control, IF(COUNT(*) = 0, ''OK'', ''BLOQUEO: hay datos que se perderian'') AS estado FROM campaigns WHERE last_email_sent_at IS NOT NULL OR last_email_recipients IS NOT NULL',
    'SELECT ''campanas con un envio de correo registrado'' AS control, ''OK: las columnas ya no existen'' AS estado');
PREPARE sentencia FROM @consulta_correo;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SELECT 'restriccion chk_campaigns_email (la V8 la elimina)' AS elemento, COUNT(*) AS presente
  FROM information_schema.TABLE_CONSTRAINTS
 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'campaigns' AND CONSTRAINT_NAME = 'chk_campaigns_email';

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

SELECT '3. columnas incluidas en las huellas (todas, en orden de posicion; en campaigns sin las que cambia la V8)' AS seccion;

SELECT TABLE_NAME AS tabla,
       COUNT(*) AS columnas,
       GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION SEPARATOR ',') AS lista
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME IN ('campaigns', 'promotions', 'promotion_variants', 'promotion_scopes', 'orders', 'order_items',
                      'permit_entity', 'role_permits', 'role_entity', 'products', 'product_variants', 'categories', 'brands',
                      'users')
   AND NOT (TABLE_NAME = 'campaigns' AND COLUMN_NAME IN ('last_email_sent_at', 'last_email_recipients', 'send_email_on_publish'))
 GROUP BY TABLE_NAME
 ORDER BY TABLE_NAME;

-- ---------------------------------------------------------------- 4. huella global por tabla

SELECT '4. huella global por tabla (filas ordenadas por clave primaria)' AS seccion;

SELECT GROUP_CONCAT(
           CONCAT('SELECT ''', tabla, ''' AS tabla, COUNT(*) AS filas, ',
                  'MD5(GROUP_CONCAT(CONCAT_WS(CHAR(31 USING utf8mb4), ', expresiones, ') ORDER BY ',
                  IF(tabla = 'role_permits', 'permit_id, role_id', 'id'), ' SEPARATOR '';'')) AS huella FROM `', tabla, '`')
           ORDER BY tabla SEPARATOR ' UNION ALL ')
  INTO @huella
  FROM (SELECT TABLE_NAME AS tabla,
               GROUP_CONCAT(
                   CONCAT('CONCAT(IF(`', COLUMN_NAME, '` IS NULL, ''N'', ''V''), '':'', IFNULL(',
                          IF(DATA_TYPE IN ('binary', 'varbinary', 'tinyblob', 'blob', 'mediumblob', 'longblob', 'bit'),
                             CONCAT('HEX(`', COLUMN_NAME, '`)'),
                             CONCAT('CAST(`', COLUMN_NAME, '` AS CHAR)')),
                          ', ''''))')
                   ORDER BY ORDINAL_POSITION SEPARATOR ', ') AS expresiones
          FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME IN ('campaigns', 'promotions', 'promotion_variants', 'promotion_scopes', 'orders', 'order_items',
                              'permit_entity', 'role_permits', 'role_entity', 'products', 'product_variants', 'categories',
                              'brands', 'users')
           AND NOT (TABLE_NAME = 'campaigns' AND COLUMN_NAME IN ('last_email_sent_at', 'last_email_recipients', 'send_email_on_publish'))
         GROUP BY TABLE_NAME) por_tabla;

SET @huella := CONCAT('SELECT * FROM (', @huella, ') t ORDER BY tabla');
PREPARE sentencia FROM @huella;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

-- ---------------------------------------------------------------- 5. estructura (sin lo que cambia la V8)

SELECT '5. estructura: columnas, indices, claves, CHECK y objetos programables (sin lo de la V8)' AS seccion;

SELECT 'estructura' AS elemento, COUNT(*) AS elementos, MD5(GROUP_CONCAT(x ORDER BY x SEPARATOR '\n')) AS huella
  FROM (
        SELECT CONCAT_WS(CHAR(31 USING utf8mb4), 'COLUMNA', TABLE_NAME, COLUMN_NAME,
                         -- la posicion de las columnas de campaigns que siguen a las que cambian no se compara:
                         -- importa el orden relativo, que ya esta cubierto por la seccion 3
                         IF(TABLE_NAME = 'campaigns', '', ORDINAL_POSITION),
                         COLUMN_TYPE, IS_NULLABLE, IFNULL(COLUMN_DEFAULT, '<NULL>'), EXTRA, IFNULL(CHARACTER_SET_NAME, ''),
                         IFNULL(COLLATION_NAME, ''), COLUMN_KEY) AS x
          FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE()
           AND NOT (TABLE_NAME = 'campaigns' AND COLUMN_NAME IN ('last_email_sent_at', 'last_email_recipients', 'send_email_on_publish'))
        UNION ALL
        SELECT CONCAT_WS(CHAR(31 USING utf8mb4), 'INDICE', TABLE_NAME, INDEX_NAME, SEQ_IN_INDEX, COLUMN_NAME, NON_UNIQUE,
                         IFNULL(SUB_PART, ''), INDEX_TYPE)
          FROM information_schema.STATISTICS
         WHERE TABLE_SCHEMA = DATABASE()
        UNION ALL
        SELECT CONCAT_WS(CHAR(31 USING utf8mb4), 'RESTRICCION', TABLE_NAME, CONSTRAINT_NAME, CONSTRAINT_TYPE)
          FROM information_schema.TABLE_CONSTRAINTS
         WHERE CONSTRAINT_SCHEMA = DATABASE() AND CONSTRAINT_NAME <> 'chk_campaigns_email'
        UNION ALL
        SELECT CONCAT_WS(CHAR(31 USING utf8mb4), 'CLAVE_FORANEA', TABLE_NAME, CONSTRAINT_NAME, REFERENCED_TABLE_NAME,
                         UPDATE_RULE, DELETE_RULE)
          FROM information_schema.REFERENTIAL_CONSTRAINTS
         WHERE CONSTRAINT_SCHEMA = DATABASE()
        UNION ALL
        SELECT CONCAT_WS(CHAR(31 USING utf8mb4), 'CHECK', CONSTRAINT_NAME,
                         REPLACE(REPLACE(REPLACE(CHECK_CLAUSE, '_latin1', ''), '_utf8mb4', ''), '_utf8mb3', ''))
          FROM information_schema.CHECK_CONSTRAINTS
         WHERE CONSTRAINT_SCHEMA = DATABASE() AND CONSTRAINT_NAME <> 'chk_campaigns_email'
        UNION ALL
        SELECT CONCAT_WS(CHAR(31 USING utf8mb4), 'TABLA', TABLE_NAME, TABLE_TYPE, IFNULL(ENGINE, ''), IFNULL(TABLE_COLLATION, ''))
          FROM information_schema.TABLES
         WHERE TABLE_SCHEMA = DATABASE()
       ) elementos;

SELECT (SELECT COUNT(*) FROM information_schema.VIEWS WHERE TABLE_SCHEMA = DATABASE()) AS vistas,
       (SELECT COUNT(*) FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA = DATABASE()) AS rutinas,
       (SELECT COUNT(*) FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA = DATABASE()) AS triggers,
       (SELECT COUNT(*) FROM information_schema.EVENTS WHERE EVENT_SCHEMA = DATABASE()) AS eventos;

-- ---------------------------------------------------------------- 6. coherencia de datos

SELECT '6. coherencia de datos' AS seccion;

SELECT 'pedidos cuyo total no es la suma de sus items' AS control, IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM orders o
 WHERE o.total <> (SELECT COALESCE(SUM(i.subtotal), 0) FROM order_items i WHERE i.order_id = o.id);

SELECT 'promociones de campana dentro de la vigencia de su campana' AS control, IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM promotions p JOIN campaigns c ON c.id = p.campaign_id
 WHERE p.start_at < c.start_at OR p.end_at > c.end_at;
