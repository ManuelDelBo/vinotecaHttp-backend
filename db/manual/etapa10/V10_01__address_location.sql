-- ============================================================================
-- Etapa 10 - Ubicacion geografica de las direcciones
-- Archivo : V10_01__address_location.sql
-- Motor   : MySQL 8.0
-- Tipo    : DDL aditivo sobre UNA tabla (addresses): 5 columnas NULL y 4 CHECK. No modifica ninguna fila.
--
-- Requiere: V10_00 sin 'BLOQUEO' y backup logico completo verificado.
-- Las direcciones existentes quedan con los campos nuevos en NULL: no se geocodifica nada automaticamente.
--
--   province               Provincia.
--   country_code           Pais, dos letras mayusculas (ISO 3166-1, por ejemplo AR).
--   latitude, longitude    Punto confirmado por el cliente (6 decimales, ~11 cm).
--   location_confirmed_at  Cuando lo confirmo (lo escribe la aplicacion, hora de Argentina).
--
-- Una sola sentencia ALTER: o se aplica completa o no se aplica. Script de ejecucion UNICA.
-- Rollback: V10_90__rollback.sql.
-- ============================================================================

ALTER TABLE addresses
    ADD COLUMN province              VARCHAR(100) NULL,
    ADD COLUMN country_code          VARCHAR(2)   NULL,
    ADD COLUMN latitude              DECIMAL(9,6) NULL,
    ADD COLUMN longitude             DECIMAL(9,6) NULL,
    ADD COLUMN location_confirmed_at DATETIME(6)  NULL,
    -- Punto y fecha de confirmacion: los tres o ninguno
    ADD CONSTRAINT chk_addresses_location_complete CHECK (
        (latitude IS NULL AND longitude IS NULL AND location_confirmed_at IS NULL)
        OR (latitude IS NOT NULL AND longitude IS NOT NULL AND location_confirmed_at IS NOT NULL)),
    ADD CONSTRAINT chk_addresses_latitude CHECK (latitude BETWEEN -90 AND 90),
    ADD CONSTRAINT chk_addresses_longitude CHECK (longitude BETWEEN -180 AND 180),
    -- 'c': distingue mayusculas, aunque la colacion de la tabla no lo haga
    ADD CONSTRAINT chk_addresses_country_code CHECK (REGEXP_LIKE(country_code, '^[A-Z]{2}$', 'c'));
