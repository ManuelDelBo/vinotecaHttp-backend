-- ============================================================================
-- Etapa 12 - Datos historicos, inventario y permisos para estadisticas
-- Archivo : V12_05__inventory_snapshots.sql
-- Tipo    : Tablas de la captura diaria de inventario. Empiezan vacias.
-- ============================================================================

CREATE TABLE inventory_snapshots (
    id             BIGINT         NOT NULL AUTO_INCREMENT,
    snapshot_date  DATE           NOT NULL,
    variant_id     BIGINT         NOT NULL,
    captured_at    DATETIME(6)    NOT NULL,
    stock          INT            NOT NULL,
    average_cost   DECIMAL(19,4)  NULL,
    cost_source    VARCHAR(32)    NULL,
    sale_price     DECIMAL(19,2)  NOT NULL,
    cost_value     DECIMAL(24,4)  NULL,
    sale_value     DECIMAL(24,2)  NOT NULL,
    variant_active BIT(1)         NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_inventory_snapshots_variant_date (variant_id, snapshot_date),
    KEY idx_inventory_snapshots_date (snapshot_date),
    CONSTRAINT fk_inventory_snapshots_variant FOREIGN KEY (variant_id) REFERENCES product_variants (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE inventory_snapshot_runs (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    snapshot_date     DATE         NOT NULL,
    status            VARCHAR(16)  NOT NULL,
    timing            VARCHAR(16)  NULL,
    started_at        DATETIME(6)  NOT NULL,
    finished_at       DATETIME(6)  NOT NULL,
    variants_captured INT          NOT NULL,
    error_message     VARCHAR(500) NULL,
    -- A lo sumo una captura exitosa por fecha, aunque haya dos instancias.
    success_date      DATE         GENERATED ALWAYS AS (IF(status = 'SUCCESS', snapshot_date, NULL)) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY uk_inventory_runs_success (success_date),
    KEY idx_inventory_runs_date (snapshot_date),
    CONSTRAINT chk_inventory_runs_status CHECK (status IN ('SUCCESS', 'FAILED', 'MISSED')),
    CONSTRAINT chk_inventory_runs_timing CHECK (timing IN ('ON_TIME', 'LATE'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
