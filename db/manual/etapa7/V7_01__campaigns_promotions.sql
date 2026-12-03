-- ============================================================================
-- Etapa 7 - Campanas y promociones
-- Archivo : V7_01__campaigns_promotions.sql
-- Version : 1.0 (propuesta, NO ejecutada en la base de desarrollo)
-- Motor   : MySQL 8.0
-- Tipo    : DDL aditivo: 4 tablas nuevas, 1 clave foranea nueva y el ENUM de permisos ampliado.
--           No modifica ninguna fila existente.
--
-- Requiere:
--   - Los scripts de db/manual/etapa2 a etapa6 ya aplicados (en particular order_items.promotion_id de la V6).
--   - Backup logico completo verificado.
--   - Aplicarlo ANTES de desplegar la version de la aplicacion que lo usa: la aplicacion arranca con
--     ddl-auto=validate y no inicia sin estas tablas; y al arrancar inserta los permisos nuevos, que necesitan el ENUM.
--
-- Cambios (ver tambien promotion_scopes mas abajo):
--   1. campaigns            Campanas: nombre, descripcion, slug unico (pagina publica), portada, vigencia
--                           (hora de Argentina, guardada tal cual), interruptor `active` y el registro del ultimo
--                           envio de correo (fecha y cantidad de destinatarios).
--   2. promotions           Promociones, con o sin campana (campaign_id NULL = independiente). Tipos:
--                           PERCENT_OFF, AMOUNT_OFF (por unidad), FIXED_PRICE (el precio va por variante) y
--                           BUY_X_PAY_Y (2x1, 3x2). Los CHECK exigen los campos de cada tipo.
--   3. promotion_variants   Variantes alcanzadas por cada promocion (alcance manual y explicito) y, para FIXED_PRICE,
--                           el precio promocional de cada variante. UNIQUE (promotion_id, product_variant_id).
--   3b. promotion_scopes    Alcances dinamicos (producto, categoria o marca completos): una fila por alcance, no por
--                           variante. Conviven con promotion_variants (variantes puntuales, unico lugar del precio fijo).
--   4. order_items.promotion_id -> promotions.id (ON DELETE SET NULL). La columna ya existe desde la V6 como BIGINT
--                           con signo, igual que promotions.id: tipo y signo compatibles. Los pedidos conservan el
--                           nombre y el detalle de la promocion como texto, asi que borrar una promocion no cambia
--                           ningun importe de un pedido: solo queda en NULL la referencia.
--   5. permit_entity.permit El permiso es un ENUM nativo de MySQL: se AGREGAN al final los 14 permisos nuevos
--                           (CAMPAIGN_* y PROMOTION_*). Sin esto el arranque de la aplicacion fallaria al insertarlos
--                           ("Data truncated"). Se conserva la definicion actual del ENUM tal cual y solo se le
--                           anexan valores (no cambia ninguna fila ni el codigo de ningun valor existente).
--
--   6. role_permits.permits_id  Columna HEREDADA que existe en la base de desarrollo (no esta en la linea base ni en las
--                           entidades): es NOT NULL sin valor por defecto, y la aplicacion inserta solo (role_id, permit_id).
--                           Al arrancar, SecurityDataInitializer da de alta los 14 permisos nuevos y los asigna a los roles:
--                           sin un valor por defecto ese INSERT falla (error 1364) y la aplicacion no inicia. Se le fija
--                           DEFAULT 0 (los 165 registros actuales ya valen 0). No se borra la columna ni se tocan datos.
--                           Solo actua si la columna existe, es NOT NULL y no tiene valor por defecto.
--
-- Las tablas antiguas offers y offer_products NO se tocan: su retiro es una etapa posterior (V8).
-- Zona horaria: las fechas se guardan en hora de Argentina (la que calcula la aplicacion con su Clock); no se
-- usa TIMESTAMP ni CURRENT_TIMESTAMP de MySQL.
--
-- Rollback: V7_90__rollback.sql.
-- Script de ejecucion UNICA.
-- ============================================================================

CREATE TABLE campaigns (
    id                    BIGINT        NOT NULL AUTO_INCREMENT,
    external_id           BINARY(16)    NOT NULL,
    name                  VARCHAR(255)  NOT NULL,
    description           VARCHAR(2000) NULL,
    slug                  VARCHAR(120)  NOT NULL,
    cover_image_path      VARCHAR(255)  NULL,
    start_at              DATETIME(6)   NOT NULL,
    end_at                DATETIME(6)   NOT NULL,
    active                BIT(1)        NOT NULL,
    last_email_sent_at    DATETIME(6)   NULL,
    last_email_recipients INT           NULL,
    created_at            DATETIME(6)   NOT NULL,
    updated_at            DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_campaigns_external_id (external_id),
    UNIQUE KEY uk_campaigns_slug (slug),
    KEY idx_campaigns_window (active, start_at, end_at),
    CONSTRAINT chk_campaigns_window CHECK (end_at > start_at),
    CONSTRAINT chk_campaigns_email CHECK (
        (last_email_sent_at IS NULL AND last_email_recipients IS NULL)
        OR (last_email_sent_at IS NOT NULL AND last_email_recipients IS NOT NULL AND last_email_recipients >= 0))
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE promotions (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    external_id    BINARY(16)    NOT NULL,
    campaign_id    BIGINT        NULL,
    name           VARCHAR(255)  NOT NULL,
    type           VARCHAR(20)   NOT NULL,
    discount_value DECIMAL(19,2) NULL,
    buy_qty        INT           NULL,
    pay_qty        INT           NULL,
    start_at       DATETIME(6)   NOT NULL,
    end_at         DATETIME(6)   NOT NULL,
    active         BIT(1)        NOT NULL,
    created_at     DATETIME(6)   NOT NULL,
    updated_at     DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_promotions_external_id (external_id),
    KEY idx_promotions_window (active, start_at, end_at),
    KEY idx_promotions_campaign (campaign_id),
    CONSTRAINT fk_promotions_campaign FOREIGN KEY (campaign_id) REFERENCES campaigns (id),
    CONSTRAINT chk_promotions_window CHECK (end_at > start_at),
    CONSTRAINT chk_promotions_type_fields CHECK (
           (type = 'PERCENT_OFF' AND discount_value IS NOT NULL AND discount_value > 0 AND discount_value <= 100
                AND buy_qty IS NULL AND pay_qty IS NULL)
        OR (type = 'AMOUNT_OFF' AND discount_value IS NOT NULL AND discount_value > 0
                AND buy_qty IS NULL AND pay_qty IS NULL)
        OR (type = 'FIXED_PRICE' AND discount_value IS NULL AND buy_qty IS NULL AND pay_qty IS NULL)
        OR (type = 'BUY_X_PAY_Y' AND discount_value IS NULL AND buy_qty IS NOT NULL AND pay_qty IS NOT NULL
                AND pay_qty >= 1 AND pay_qty < buy_qty))
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE promotion_variants (
    id                 BIGINT        NOT NULL AUTO_INCREMENT,
    promotion_id       BIGINT        NOT NULL,
    product_variant_id BIGINT        NOT NULL,
    fixed_price        DECIMAL(19,2) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_promotion_variants_pair (promotion_id, product_variant_id),
    KEY idx_promotion_variants_variant (product_variant_id),
    CONSTRAINT fk_promotion_variants_promotion FOREIGN KEY (promotion_id) REFERENCES promotions (id) ON DELETE CASCADE,
    CONSTRAINT fk_promotion_variants_variant FOREIGN KEY (product_variant_id) REFERENCES product_variants (id),
    CONSTRAINT chk_promotion_variants_price CHECK (fixed_price IS NULL OR fixed_price > 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

-- Alcances DINAMICOS: producto, categoria o marca completos. No se generan filas por cada producto o variante: la
-- pertenencia se resuelve al consultar los precios, asi que lo que se cree o mueva despues entra (o sale) solo.
-- Las FK a products/categories/brands no tienen accion referencial (RESTRICT): por eso pueden figurar en el CHECK.
CREATE TABLE promotion_scopes (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    promotion_id BIGINT      NOT NULL,
    scope_type   VARCHAR(10) NOT NULL,
    product_id   BIGINT      NULL,
    category_id  BIGINT      NULL,
    brand_id     BIGINT      NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_promotion_scopes_product (promotion_id, product_id),
    UNIQUE KEY uk_promotion_scopes_category (promotion_id, category_id),
    UNIQUE KEY uk_promotion_scopes_brand (promotion_id, brand_id),
    KEY idx_promotion_scopes_product (product_id),
    KEY idx_promotion_scopes_category (category_id),
    KEY idx_promotion_scopes_brand (brand_id),
    CONSTRAINT fk_promotion_scopes_promotion FOREIGN KEY (promotion_id) REFERENCES promotions (id) ON DELETE CASCADE,
    CONSTRAINT fk_promotion_scopes_product FOREIGN KEY (product_id) REFERENCES products (id),
    CONSTRAINT fk_promotion_scopes_category FOREIGN KEY (category_id) REFERENCES categories (id),
    CONSTRAINT fk_promotion_scopes_brand FOREIGN KEY (brand_id) REFERENCES brands (id),
    CONSTRAINT chk_promotion_scopes_target CHECK (
           (scope_type = 'PRODUCT'  AND product_id  IS NOT NULL AND category_id IS NULL     AND brand_id IS NULL)
        OR (scope_type = 'CATEGORY' AND category_id IS NOT NULL AND product_id  IS NULL     AND brand_id IS NULL)
        OR (scope_type = 'BRAND'    AND brand_id    IS NOT NULL AND product_id  IS NULL     AND category_id IS NULL))
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

ALTER TABLE order_items
    ADD CONSTRAINT fk_order_items_promotion FOREIGN KEY (promotion_id) REFERENCES promotions (id) ON DELETE SET NULL;

-- Permisos nuevos: se anexan al ENUM actual (sin reescribir los valores existentes). Si ya estan, no se hace nada.
SET @permit_enum := (SELECT COLUMN_TYPE FROM information_schema.COLUMNS
                      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit');

SET @alter_permisos := IF(@permit_enum LIKE '%''PROMOTION_MANAGE_SCOPE''%',
    'SELECT ''Los permisos de campanas y promociones ya estan en el ENUM'' AS aviso',
    CONCAT('ALTER TABLE permit_entity MODIFY COLUMN permit ',
           LEFT(@permit_enum, CHAR_LENGTH(@permit_enum) - 1),
           ',''CAMPAIGN_CREATE'',''CAMPAIGN_READ'',''CAMPAIGN_LIST'',''CAMPAIGN_UPDATE'',''CAMPAIGN_ACTIVATE'',',
           '''CAMPAIGN_DEACTIVATE'',''CAMPAIGN_SEND_EMAIL'',',
           '''PROMOTION_CREATE'',''PROMOTION_READ'',''PROMOTION_LIST'',''PROMOTION_UPDATE'',''PROMOTION_ACTIVATE'',',
           '''PROMOTION_DEACTIVATE'',''PROMOTION_MANAGE_SCOPE'') NOT NULL'));

PREPARE sentencia FROM @alter_permisos;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

-- Columna heredada role_permits.permits_id: valor por defecto para que el alta de permisos de la aplicacion funcione.
SET @alter_heredada := (SELECT IF(COUNT(*) = 1,
    'ALTER TABLE role_permits ALTER COLUMN permits_id SET DEFAULT 0',
    'SELECT ''role_permits.permits_id no existe, ya tiene valor por defecto o admite nulos: nada que hacer'' AS aviso')
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'role_permits' AND COLUMN_NAME = 'permits_id'
   AND IS_NULLABLE = 'NO' AND COLUMN_DEFAULT IS NULL);

PREPARE sentencia FROM @alter_heredada;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;
