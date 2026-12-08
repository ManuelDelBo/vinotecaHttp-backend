package com.utn.corralon.features.stats.repository;

/**
 * Dimensiones de agrupacion de las lineas vendidas. key es NULL cuando la linea no guarda ese dato historico: nunca se
 * completa con la categoria, marca o proveedor actuales. El producto si se puede identificar por la variante vendida.
 */
public enum SaleDimension {
    PRODUCT("CONCAT('i', COALESCE(i.product_id_snapshot, v.product_id))", "i.product_name_snapshot",
            "LEFT JOIN products d ON d.id = COALESCE(i.product_id_snapshot, v.product_id)"),
    CATEGORY("COALESCE(CONCAT('i', i.category_id_snapshot), CONCAT('n', i.category_name_snapshot))",
            "i.category_name_snapshot", "LEFT JOIN categories d ON d.id = i.category_id_snapshot"),
    BRAND("COALESCE(CONCAT('i', i.brand_id_snapshot), CONCAT('n', i.brand_name_snapshot))",
            "i.brand_name_snapshot", "LEFT JOIN brands d ON d.id = i.brand_id_snapshot"),
    SUPPLIER("COALESCE(CONCAT('i', i.supplier_id_snapshot), CONCAT('n', i.supplier_name_snapshot))",
            "i.supplier_name_snapshot", "LEFT JOIN suppliers d ON d.id = i.supplier_id_snapshot");

    final String key;
    final String snapshotName;
    final String join;

    SaleDimension(String key, String snapshotName, String join) {
        this.key = key;
        this.snapshotName = snapshotName;
        this.join = join;
    }

    /** Columnas group_key, id y name (el nombre de la venta mas reciente). */
    String columns() {
        return key + " AS group_key, MAX(BIN_TO_UUID(d.external_id)) AS id, COALESCE(SUBSTRING_INDEX(GROUP_CONCAT("
                + snapshotName + " ORDER BY pm.approved_at DESC, i.id DESC SEPARATOR '\\n'), '\\n', 1), MAX(d.name))"
                + " AS name";
    }
}
