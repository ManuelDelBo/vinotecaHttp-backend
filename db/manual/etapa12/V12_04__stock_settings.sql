-- ============================================================================
-- Etapa 12 - Datos historicos, inventario y permisos para estadisticas
-- Archivo : V12_04__stock_settings.sql
-- Tipo    : Tabla de configuracion (una sola fila) con el stock minimo inicial: 10.
-- ============================================================================

CREATE TABLE stock_settings (
    id                  INT         NOT NULL,
    low_stock_threshold INT         NOT NULL,
    updated_at          DATETIME(6) NULL,
    updated_by_user_id  BIGINT      NULL,
    PRIMARY KEY (id),
    CONSTRAINT chk_stock_settings_single CHECK (id = 1),
    CONSTRAINT chk_stock_settings_threshold CHECK (low_stock_threshold >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

INSERT INTO stock_settings (id, low_stock_threshold) VALUES (1, 10);
