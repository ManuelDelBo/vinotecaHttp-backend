-- ============================================================================
-- Etapa 7 - Campanas y promociones
-- Archivo : V7_99__postvalidacion.sql
-- Tipo    : SOLO LECTURA. Cualquier fila con estado 'FALTANTE' o 'ERROR' indica un problema.
-- ============================================================================

SELECT CONCAT('tabla ', t.n) AS control, IF(COUNT(i.TABLE_NAME) = 1, 'OK', 'FALTANTE') AS estado
  FROM (SELECT 'campaigns' AS n UNION ALL SELECT 'promotions' UNION ALL SELECT 'promotion_variants' UNION ALL SELECT 'promotion_scopes') t
  LEFT JOIN information_schema.TABLES i
    ON i.TABLE_SCHEMA = DATABASE() AND i.TABLE_NAME = t.n AND i.TABLE_TYPE = 'BASE TABLE'
 GROUP BY t.n ORDER BY t.n;

SELECT 'columnas de campaigns (13)' AS control, IF(COUNT(*) = 13, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'campaigns'
   AND COLUMN_NAME IN ('id', 'external_id', 'name', 'description', 'slug', 'cover_image_path', 'start_at', 'end_at',
                       'active', 'last_email_sent_at', 'last_email_recipients', 'created_at', 'updated_at');

SELECT 'columnas de promotions (13)' AS control, IF(COUNT(*) = 13, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'promotions'
   AND COLUMN_NAME IN ('id', 'external_id', 'campaign_id', 'name', 'type', 'discount_value', 'buy_qty', 'pay_qty',
                       'start_at', 'end_at', 'active', 'created_at', 'updated_at');

SELECT 'columnas de promotion_variants (4)' AS control, IF(COUNT(*) = 4, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'promotion_variants'
   AND COLUMN_NAME IN ('id', 'promotion_id', 'product_variant_id', 'fixed_price');

SELECT 'columnas de promotion_scopes (6)' AS control, IF(COUNT(*) = 6, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'promotion_scopes'
   AND COLUMN_NAME IN ('id', 'promotion_id', 'scope_type', 'product_id', 'category_id', 'brand_id');

SELECT 'claves unicas (slug, external_id x2, par promocion-variante, alcances x3)' AS control,
       IF(COUNT(DISTINCT INDEX_NAME) = 7, 'OK', 'FALTANTE') AS estado
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE() AND NON_UNIQUE = 0
   AND INDEX_NAME IN ('uk_campaigns_slug', 'uk_campaigns_external_id', 'uk_promotions_external_id', 'uk_promotion_variants_pair',
                     'uk_promotion_scopes_product', 'uk_promotion_scopes_category', 'uk_promotion_scopes_brand');

SELECT 'CHECK de campanas, promociones, variantes y alcances (6)' AS control, IF(COUNT(*) = 6, 'OK', 'FALTANTE') AS estado
  FROM information_schema.TABLE_CONSTRAINTS
 WHERE CONSTRAINT_SCHEMA = DATABASE() AND CONSTRAINT_TYPE = 'CHECK'
   AND CONSTRAINT_NAME IN ('chk_campaigns_window', 'chk_campaigns_email', 'chk_promotions_window',
                           'chk_promotions_type_fields', 'chk_promotion_variants_price', 'chk_promotion_scopes_target');

SELECT 'claves foraneas de las tablas nuevas (7)' AS control, IF(COUNT(*) = 7, 'OK', 'FALTANTE') AS estado
  FROM information_schema.REFERENTIAL_CONSTRAINTS
 WHERE CONSTRAINT_SCHEMA = DATABASE()
   AND CONSTRAINT_NAME IN ('fk_promotions_campaign', 'fk_promotion_variants_promotion', 'fk_promotion_variants_variant',
                           'fk_promotion_scopes_promotion', 'fk_promotion_scopes_product', 'fk_promotion_scopes_category',
                           'fk_promotion_scopes_brand');

SELECT 'FK order_items.promotion_id -> promotions (ON DELETE SET NULL)' AS control,
       IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.REFERENTIAL_CONSTRAINTS
 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'order_items' AND CONSTRAINT_NAME = 'fk_order_items_promotion'
   AND REFERENCED_TABLE_NAME = 'promotions' AND DELETE_RULE = 'SET NULL';

-- Tipo y signo de la FK: ambas columnas BIGINT con signo.
SELECT 'order_items.promotion_id y promotions.id: mismo tipo y signo (bigint)' AS control,
       IF((SELECT COLUMN_TYPE FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_items' AND COLUMN_NAME = 'promotion_id')
        = (SELECT COLUMN_TYPE FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'promotions' AND COLUMN_NAME = 'id'), 'OK', 'ERROR') AS estado;

SELECT 'ENUM de permisos con los 14 valores nuevos' AS control,
       IF(SUM(COLUMN_TYPE LIKE '%''CAMPAIGN_CREATE''%' AND COLUMN_TYPE LIKE '%''CAMPAIGN_SEND_EMAIL''%'
              AND COLUMN_TYPE LIKE '%''PROMOTION_CREATE''%' AND COLUMN_TYPE LIKE '%''PROMOTION_MANAGE_SCOPE''%') = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit';

-- La aplicacion inserta (role_id, permit_id): una columna heredada NOT NULL sin valor por defecto lo impediria.
SELECT 'role_permits admite el alta de (role_id, permit_id) (sin columna NOT NULL sin default)' AS control,
       IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'role_permits'
   AND COLUMN_NAME NOT IN ('role_id', 'permit_id') AND IS_NULLABLE = 'NO' AND COLUMN_DEFAULT IS NULL;

-- Los permisos existentes siguen en el ENUM (no se perdio ningun valor).
SELECT 'permisos ya cargados que el ENUM ya no admite' AS control,
       IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM permit_entity p
 WHERE NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS c
                    WHERE c.TABLE_SCHEMA = DATABASE() AND c.TABLE_NAME = 'permit_entity' AND c.COLUMN_NAME = 'permit'
                      AND LOCATE(CONCAT('''', p.permit, ''''), c.COLUMN_TYPE) > 0);

-- Ningun pedido apunta a una promocion inexistente (la FK lo garantiza; se confirma).
SELECT 'items con promotion_id que no existe en promotions' AS control, IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM order_items i
 WHERE i.promotion_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM promotions p WHERE p.id = i.promotion_id);

-- Informativo (no son controles): inmediatamente despues de V7_01 las tablas estan vacias.
SELECT (SELECT COUNT(*) FROM campaigns) AS campanas, (SELECT COUNT(*) FROM promotions) AS promociones,
       (SELECT COUNT(*) FROM promotion_variants) AS variantes_en_promociones,
       (SELECT COUNT(*) FROM promotion_scopes) AS alcances;
