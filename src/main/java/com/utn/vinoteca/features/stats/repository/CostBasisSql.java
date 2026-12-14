package com.utn.vinoteca.features.stats.repository;

/**
 * Clasificacion del origen de un costo. MIXED se decide por el origen inicial de la variante (la estimacion solo pudo
 * entrar por ahi): inicial declarado = informado; inicial estimado = estimado; sin ese dato = no verificable.
 */
final class CostBasisSql {

    private CostBasisSql() {
    }

    static String of(String cost, String source) {
        return "CASE WHEN " + cost + " IS NULL THEN 'MISSING' "
                + "WHEN " + source + " IN ('DECLARED', 'PURCHASE') THEN 'INFORMED' "
                + "WHEN " + source + " = 'ESTIMATED_INITIAL_COST' THEN 'ESTIMATED' "
                + "WHEN " + source + " = 'MIXED' AND v.initial_cost_source = 'DECLARED' THEN 'INFORMED' "
                + "WHEN " + source + " = 'MIXED' AND v.initial_cost_source = 'ESTIMATED_INITIAL_COST' THEN 'ESTIMATED' "
                + "ELSE 'UNVERIFIABLE' END";
    }
}
