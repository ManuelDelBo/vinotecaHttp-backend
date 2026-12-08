-- ============================================================================
-- Etapa 12 - Datos historicos, inventario y permisos para estadisticas
-- Archivo : V12_02__sales_snapshots.sql
-- Tipo    : DDL aditivo sobre order_items. Las lineas anteriores quedan en NULL (se desconoce): no se reconstruyen.
-- ============================================================================

ALTER TABLE order_items
    ADD COLUMN snapshot_recorded_at   DATETIME(6)  NULL,
    ADD COLUMN product_id_snapshot    BIGINT       NULL,
    ADD COLUMN category_id_snapshot   BIGINT       NULL,
    ADD COLUMN category_name_snapshot VARCHAR(255) NULL,
    ADD COLUMN brand_id_snapshot      BIGINT       NULL,
    ADD COLUMN brand_name_snapshot    VARCHAR(255) NULL,
    ADD COLUMN supplier_id_snapshot   BIGINT       NULL,
    ADD COLUMN supplier_name_snapshot VARCHAR(255) NULL,
    ADD COLUMN campaign_id_snapshot   BIGINT       NULL,
    ADD COLUMN campaign_name_snapshot VARCHAR(255) NULL,
    ADD CONSTRAINT fk_order_items_product_snapshot FOREIGN KEY (product_id_snapshot)
        REFERENCES products (id) ON DELETE SET NULL,
    ADD CONSTRAINT fk_order_items_category_snapshot FOREIGN KEY (category_id_snapshot)
        REFERENCES categories (id) ON DELETE SET NULL,
    ADD CONSTRAINT fk_order_items_brand_snapshot FOREIGN KEY (brand_id_snapshot)
        REFERENCES brands (id) ON DELETE SET NULL,
    ADD CONSTRAINT fk_order_items_supplier_snapshot FOREIGN KEY (supplier_id_snapshot)
        REFERENCES suppliers (id) ON DELETE SET NULL,
    ADD CONSTRAINT fk_order_items_campaign_snapshot FOREIGN KEY (campaign_id_snapshot)
        REFERENCES campaigns (id) ON DELETE SET NULL;
