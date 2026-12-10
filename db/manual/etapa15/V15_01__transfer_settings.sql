-- ============================================================================
-- Etapa 15 - Datos de cobro por transferencia
-- Archivo : V15_01__transfer_settings.sql
-- Tipo    : Tabla nueva (vacia: la carga un administrador desde la aplicacion) y cuatro columnas NULL en payments con la
--           copia de la cuenta usada por cada pedido. No modifica filas. Ejecutar una sola vez: si algo ya existe, falla.
-- ============================================================================

SET NAMES utf8mb4;

CREATE TABLE transfer_settings (
    id                 INT          NOT NULL,
    holder             VARCHAR(100) NOT NULL,
    bank               VARCHAR(100) NOT NULL,
    cbu                VARCHAR(22)  NOT NULL,
    alias              VARCHAR(20)  NOT NULL,
    whatsapp           VARCHAR(15)  NOT NULL,
    updated_at         DATETIME(6)  NULL,
    updated_by_user_id BIGINT       NULL,
    PRIMARY KEY (id),
    CONSTRAINT chk_transfer_settings_single CHECK (id = 1),
    CONSTRAINT chk_transfer_settings_cbu CHECK (cbu REGEXP '^[0-9]{22}$')
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

ALTER TABLE payments
    ADD COLUMN transfer_holder VARCHAR(100) NULL,
    ADD COLUMN transfer_bank   VARCHAR(100) NULL,
    ADD COLUMN transfer_cbu    VARCHAR(22)  NULL,
    ADD COLUMN transfer_alias  VARCHAR(20)  NULL;
