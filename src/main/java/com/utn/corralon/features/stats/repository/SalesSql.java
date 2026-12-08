package com.utn.corralon.features.stats.repository;

/** Fragmentos compartidos: que es una venta y como se agrupa. */
public final class SalesSql {

    private SalesSql() {
    }

    /** Venta: pedido PAID con pago APPROVED, ubicada por la fecha de aprobacion. */
    public static final String SALES = """
             FROM payments pm
             JOIN orders o ON o.id = pm.order_id
            WHERE pm.status = 'APPROVED' AND o.status = 'PAID'
              AND pm.approved_at >= :start AND pm.approved_at < :end
            """;

    public static final String LINES = """
             FROM payments pm
             JOIN orders o ON o.id = pm.order_id
             JOIN order_items i ON i.order_id = o.id
             JOIN product_variants v ON v.id = i.product_variant_id
            """;

    public static final String LINES_FILTER = """
            WHERE pm.status = 'APPROVED' AND o.status = 'PAID'
              AND pm.approved_at >= :start AND pm.approved_at < :end
            """;

    /** Toda fecha que no se registro al aprobar es aproximada. */
    public static final String APPROXIMATE = "COALESCE(pm.approved_at_source, '') <> 'RECORDED'";
}
